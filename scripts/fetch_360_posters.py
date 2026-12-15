# -*- coding: utf-8 -*-
"""
兜底：用 360 图片搜索补齐豆瓣没抓到的海报（仅 poster_path like 'gen_%' 的影片）。
挑选规则：宽 >= 350、竖版（h/w >= 1.25）、标题含海报/电影/剧照优先，取面积最大者。
结果人工抽检后再决定保留。
"""
import argparse
import json
import os
import random
import time
import urllib.parse

import pymysql
import requests

DB = dict(host="localhost", user="root", password="a1572817043", database="movie_db", charset="utf8mb4")
UPLOAD = r"C:\Users\树叶\Downloads\-movies_project-main\-movies_project-main\backend\movie_uploads"
LOG = r"C:\Users\树叶\Downloads\-movies_project-main\-movies_project-main\scripts\poster_360_log.json"
UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
sess = requests.Session()
sess.headers.update({"User-Agent": UA, "Referer": "https://image.so.com/"})


def search(title):
    q = f"{title} 电影海报"
    r = sess.get("https://image.so.com/j", params={"q": q, "src": "srp", "sn": 0, "pn": 24}, timeout=20)
    if r.status_code != 200:
        return []
    try:
        return r.json().get("list", []) or []
    except Exception:
        return []


def pick(items):
    best = None
    for x in items:
        try:
            w, h = int(x.get("width") or 0), int(x.get("height") or 0)
        except Exception:
            continue
        if w < 350 or h < w * 1.25:
            continue
        url = x.get("img") or x.get("thumb")
        if not url:
            continue
        kw = 1 if any(k in (x.get("title") or "") for k in ("海报", "电影", "剧照")) else 0
        score = w * h + kw * 1_000_000
        if best is None or score > best[0]:
            best = (score, url, x.get("title"), (w, h))
    return best


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    conn = pymysql.connect(**DB)
    cur = conn.cursor()
    cur.execute("SELECT id, title FROM movies WHERE poster_path LIKE 'gen_%' ORDER BY id")
    movies = cur.fetchall()
    if args.limit:
        movies = movies[:args.limit]

    log = {"ok": [], "miss": []}
    for i, (mid, title) in enumerate(movies, 1):
        items = search(title)
        best = pick(items)
        if not best:
            log["miss"].append({"id": mid, "title": title})
            print(f"[{i}/{len(movies)}] MISS {title}")
        else:
            _, url, t, size = best
            if args.dry_run:
                print(f"[{i}/{len(movies)}] CAND {title} {size} {url[:80]}")
                log["ok"].append({"id": mid, "title": title, "url": url, "size": size})
            else:
                try:
                    r = sess.get(url, timeout=25)
                    if not (r.status_code == 200 and len(r.content) > 15000):
                        # 源站防盗链时退回 360 CDN 缩略图
                        thumb = next((y.get("thumb") for y in items if (y.get("img") or "") == url), None)
                        if thumb:
                            r = sess.get(thumb, timeout=25)
                    if r.status_code == 200 and len(r.content) > 15000:
                        fname = f"db_{mid}.jpg"
                        with open(os.path.join(UPLOAD, fname), "wb") as f:
                            f.write(r.content)
                        cur.execute("UPDATE movies SET poster_path=%s WHERE id=%s", (fname, mid))
                        log["ok"].append({"id": mid, "title": title, "file": fname, "size": size, "src": url})
                        print(f"[{i}/{len(movies)}] OK {title} {size}")
                    else:
                        log["miss"].append({"id": mid, "title": title, "reason": f"http {r.status_code}"})
                        print(f"[{i}/{len(movies)}] FAIL {title} http={r.status_code}")
                except Exception as e:
                    log["miss"].append({"id": mid, "title": title, "reason": str(e)})
                    print(f"[{i}/{len(movies)}] FAIL {title} {e}")
        time.sleep(random.uniform(0.8, 1.4))
    conn.commit()
    with open(LOG, "w", encoding="utf-8") as f:
        json.dump(log, f, ensure_ascii=False, indent=1)
    print(f"done ok={len(log['ok'])} miss={len(log['miss'])}")
    conn.close()


if __name__ == "__main__":
    main()
