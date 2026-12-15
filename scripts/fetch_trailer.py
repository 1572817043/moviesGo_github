#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
预告片流水线：yt-dlp 下载 → 上传 COS → 回写 movies.trailer_path。

用法：
    python scripts/fetch_trailer.py --movie-id 21 --url "https://www.bilibili.com/video/BV1xx411c7mD"
    python scripts/fetch_trailer.py --movie-id 21 --url "..." --cookie ~/bili_cookie.txt   # 1080P 需要登录 cookie
    python scripts/fetch_trailer.py --movie-id 21 --url "..." --dry-run                    # 只下载不上传

依赖：yt-dlp、ffmpeg（合并音视频）；COS 凭证从 ~/.moviego/cos.env 读取。
"""
import argparse
import hashlib
import hmac
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.parse

import pymysql
import requests

ENV = os.path.expanduser(r"~\.moviego\cos.env")
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def load_conf():
    conf = {}
    with open(ENV, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                conf[k] = v
    return conf


def db_config():
    user, pwd, name = "root", "", "movie_db"
    path = os.path.join(ROOT, "backend", "src", "main", "resources", "application.yml")
    text = open(path, encoding="utf-8").read()
    m = re.search(r"username:\s*\$\{[^:}]+:([^}]+)\}", text)
    if m:
        user = m.group(1)
    m = re.search(r"password:\s*\$\{[^:}]+:([^}]+)\}", text)
    if m:
        pwd = m.group(1)
    m = re.search(r"DB_NAME:([^}]+)\}", text)
    if m:
        name = m.group(1)
    return user, pwd, name


def sign(method, path, conf):
    now = int(time.time())
    exp = now + 3600
    key_time = f"{now};{exp}"
    host = f"{conf['COS_BUCKET']}.cos.{conf['COS_REGION']}.myqcloud.com"
    http_string = f"{method.lower()}\n{path}\n\nhost={host}\n"
    string_to_sign = f"sha1\n{key_time}\n{hashlib.sha1(http_string.encode()).hexdigest()}\n"
    sign_key = hmac.new(conf["COS_SECRET_KEY"].encode(), key_time.encode(), hashlib.sha1).hexdigest()
    sig = hmac.new(sign_key.encode(), string_to_sign.encode(), hashlib.sha1).hexdigest()
    auth = ("q-sign-algorithm=sha1&q-ak=%s&q-sign-time=%s&q-key-time=%s"
            "&q-header-list=host&q-url-param-list=&q-signature=%s") % (
        conf["COS_SECRET_ID"], key_time, key_time, sig)
    return host, auth


def download(url, workdir, cookie_file=None, max_height=1080):
    out = os.path.join(workdir, "%(id)s.%(ext)s")
    cmd = [
        "yt-dlp",
        "-f", f"bv*[height<={max_height}][format_note!*=高码率][vcodec^=avc]+ba[ext=m4a]/bv*[height<={max_height}]+ba/b[height<={max_height}]",
        "--merge-output-format", "mp4",
        "--no-playlist",
        "-o", out,
    ]
    if cookie_file:
        cmd += ["--cookies", cookie_file]
    cmd.append(url)
    print("[yt-dlp]", " ".join(cmd[:6]), "...")
    subprocess.run(cmd, check=True)
    files = [f for f in os.listdir(workdir) if f.endswith(".mp4")]
    if not files:
        raise RuntimeError("下载完成但没找到 mp4")
    return os.path.join(workdir, max(files, key=lambda f: os.path.getsize(os.path.join(workdir, f))))


def upload(conf, local, movie_id):
    name = f"{movie_id}_{int(time.time())}.mp4"
    key = conf.get("TRAILER_PREFIX", "trailers/") + name
    path = "/" + urllib.parse.quote(key, safe="/")
    host, auth = sign("PUT", path, conf)
    url = f"https://{host}{path}"
    print(f"[cos] upload {os.path.getsize(local) / 1024 / 1024:.1f} MB -> {key}")
    with open(local, "rb") as f:
        r = requests.put(url, data=f, timeout=300, headers={
            "Authorization": auth,
            "Host": host,
            "Content-Type": "video/mp4",
        })
    if r.status_code not in (200, 204):
        raise RuntimeError(f"COS {r.status_code}: {r.text[:200]}")
    return name, url


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--movie-id", type=int, required=True)
    ap.add_argument("--url", required=True)
    ap.add_argument("--cookie", default=None, help="B 站登录 cookie 文件（Netscape 格式）")
    ap.add_argument("--max-height", type=int, default=1080)
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    for tool in ("yt-dlp", "ffmpeg"):
        if not shutil.which(tool):
            sys.exit(f"缺少 {tool}，请先安装")

    workdir = tempfile.mkdtemp(prefix="trailer_")
    try:
        local = download(args.url, workdir, args.cookie, args.max_height)
        print("[file]", local, f"{os.path.getsize(local) / 1024 / 1024:.1f} MB")
        if args.dry_run:
            print("[dry-run] 不上传，文件保留在", local)
            return
        conf = load_conf()
        name, url = upload(conf, local, args.movie_id)

        user, pwd, db = db_config()
        conn = pymysql.connect(host="127.0.0.1", user=user, password=pwd, database=db, charset="utf8mb4")
        with conn.cursor() as cur:
            cur.execute("UPDATE movies SET trailer_path=%s, update_time=NOW() WHERE id=%s", (name, args.movie_id))
            conn.commit()
        conn.close()
        print("[db] movies.trailer_path ->", name)
        print("[url]", url)
    finally:
        shutil.rmtree(workdir, ignore_errors=True)


if __name__ == "__main__":
    main()
