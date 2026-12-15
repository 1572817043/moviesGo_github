#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
按片名在 B 站搜索预告片并挑一条最像官方的，写回 movies.trailer_path（BV 号）。

用法：
    python scripts/discover_trailers.py --dry-run --limit 10
    python scripts/discover_trailers.py --apply --limit 50
    python scripts/discover_trailers.py --apply          # 全部缺 BV 的影片

筛选逻辑（避免下到二创/解说）：
- 标题必须包含片名；
- 加分：含“预告/定档/首支”、时长 60–240 秒、播放量高；
- 扣分：含“二创/混剪/剪辑/解说/配音/恶搞/reaction”，或时长明显不对。
"""
import argparse
import hashlib
import json
import os
import re
import sys
import time
import urllib.parse

import pymysql
import requests

COOKIE_FILE = os.path.expanduser(r"~\.moviego\bili_cookies.txt")
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BAD_WORDS = ["二创", "混剪", "剪辑", "解说", "配音", "恶搞", "reaction", " Reaction", "片段", "合集",
             "自制", "饭制", "伪预告", "重制", "AI超清", "搬运"]
GOOD_WORDS = ["预告", "定档", "首支", "正式", "终极"]
MIXIN_ORDER = [46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35, 27, 43, 5, 49, 33, 9,
               42, 19, 29, 28, 14, 39, 12, 38, 41, 13, 37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1,
               60, 51, 30, 4, 22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52]


def cookies():
    result = {}
    for line in open(COOKIE_FILE, encoding="utf-8"):
        if line.startswith("#") or not line.strip():
            continue
        parts = line.rstrip("\n").split("\t")
        if len(parts) >= 7:
            result[parts[5]] = parts[6]
    return result


def session_and_keys():
    jar = cookies()
    headers = {
        "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                      "(KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36",
        "Referer": "https://www.bilibili.com/",
        "Origin": "https://www.bilibili.com",
        "Cookie": "; ".join(f"{k}={v}" for k, v in jar.items()),
    }
    sess = requests.Session()
    nav = sess.get("https://api.bilibili.com/x/web-interface/nav", headers=headers, timeout=15).json()
    if not nav.get("data", {}).get("isLogin"):
        sys.exit("B 站 cookie 无效或已过期，请重新导出")
    img = nav["data"]["wbi_img"]["img_url"].rsplit("/", 1)[-1].split(".")[0]
    sub = nav["data"]["wbi_img"]["sub_url"].rsplit("/", 1)[-1].split(".")[0]
    mixin = "".join((img + sub)[i] for i in MIXIN_ORDER)[:32]
    return sess, headers, mixin


def search(sess, headers, mixin, keyword):
    params = {"search_type": "video", "keyword": keyword, "page": 1, "wts": int(time.time())}
    query = urllib.parse.urlencode(sorted(params.items()))
    params["w_rid"] = hashlib.md5((query + mixin).encode()).hexdigest()
    resp = sess.get("https://api.bilibili.com/x/web-interface/wbi/search/type",
                    params=params, headers=headers, timeout=20).json()
    if resp.get("code") == 0:
        result = (resp.get("data") or {}).get("result") or []
        if result:
            return result
    # wbi 接口在搜索频繁时会只返回 v_voucher（风控），退回旧接口再试一次
    old = sess.get("https://api.bilibili.com/x/web-interface/search/type",
                   params={"search_type": "video", "keyword": keyword},
                   headers=headers, timeout=20).json()
    return (old.get("data") or {}).get("result") or []


def score(title, item):
    name = re.sub(r"<[^>]+>", "", item.get("title") or "")
    if title not in name:
        return -99, name
    s = 3
    if any(w in name for w in GOOD_WORDS):
        s += 2
    if "官方" in name or "电影" in name:
        s += 1
    if any(w in name for w in BAD_WORDS):
        s -= 6
    duration = item.get("duration") or ""
    seconds = 0
    if re.match(r"^\d+:\d+$", duration):
        m, sec = duration.split(":")
        seconds = int(m) * 60 + int(sec)
    elif re.match(r"^\d+:\d+:\d+$", duration):
        h, m, sec = duration.split(":")
        seconds = int(h) * 3600 + int(m) * 60 + int(sec)
    if 60 <= seconds <= 240:
        s += 2
    elif seconds < 30 or seconds > 420:
        s -= 3
    play = item.get("play") or 0
    s += min(play / 1_000_000, 2)
    return s, name


def best_candidate(title, items):
    scored = [(score(title, it)[0], score(title, it)[1], it) for it in items]
    scored.sort(key=lambda x: x[0], reverse=True)
    return scored[0] if scored and scored[0][0] >= 5 else None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--apply", action="store_true")
    ap.add_argument("--sleep", type=float, default=1.2)
    args = ap.parse_args()
    if not args.dry_run and not args.apply:
        sys.exit("请指定 --dry-run 或 --apply")

    user, pwd, db = "root", "a1572817043", "movie_db"
    conn = pymysql.connect(host="127.0.0.1", user=user, password=pwd, database=db, charset="utf8mb4")
    cur = conn.cursor()
    cur.execute("SELECT id,title FROM movies WHERE trailer_path IS NULL OR trailer_path='' ORDER BY id")
    rows = cur.fetchall()
    if args.limit:
        rows = rows[:args.limit]
    print(f"待补预告片：{len(rows)} 部")

    sess, headers, mixin = session_and_keys()
    picked = skipped = 0
    log = []
    for i, (mid, title) in enumerate(rows, 1):
        try:
            items = search(sess, headers, mixin, f"{title} 预告片")
        except Exception as exc:
            print(f"[{i}/{len(rows)}] {title} 搜索失败：{exc}")
            skipped += 1
            continue
        best = best_candidate(title, items)
        if not best:
            print(f"[{i}/{len(rows)}] -  {title}：没有靠谱结果")
            skipped += 1
            log.append({"id": mid, "title": title, "bvid": None})
        else:
            s, name, item = best
            bvid = item.get("bvid")
            print(f"[{i}/{len(rows)}] +  {title} -> {bvid} | {name[:40]} | {s:.1f}")
            log.append({"id": mid, "title": title, "bvid": bvid, "candidate": name, "score": round(s, 1)})
            if args.apply:
                cur.execute("UPDATE movies SET trailer_path=%s WHERE id=%s", (bvid, mid))
                conn.commit()
            picked += 1
        time.sleep(args.sleep)

    out = os.path.join(ROOT, "trailer_discover.json")
    with open(out, "w", encoding="utf-8") as f:
        json.dump(log, f, ensure_ascii=False, indent=2)
    conn.close()
    print(f"完成：命中 {picked}，跳过 {skipped}，明细 {out}")


if __name__ == "__main__":
    main()
