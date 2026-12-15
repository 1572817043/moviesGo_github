# -*- coding: utf-8 -*-
"""
从豆瓣抓取电影海报（替换 poster_path 以 gen_ 开头的自动生成海报）。

数据源：
  1) 移动端搜索接口 m.douban.com/rexxar/api/v2/search/subjects（主力，配额独立）
  2) 网页 suggest 接口 movie.douban.com/j/subject_suggest（备用）
图片：
  从 cover_url 中提取 pXXXX.jpg 图片 ID，拼 img9/img3 的 l_ratio_poster 大图（约 1080×1600），
  失败再退回签名 URL。

用法：
  python scripts/fetch_douban_posters.py --limit 20
  python scripts/fetch_douban_posters.py
  python scripts/fetch_douban_posters.py --dry-run
"""
import argparse
import difflib
import json
import os
import random
import re
import time

import pymysql
import requests

DB = dict(host="localhost", user="root", password="a1572817043", database="movie_db", charset="utf8mb4")
UPLOAD = r"C:\Users\树叶\Downloads\-movies_project-main\-movies_project-main\backend\movie_uploads"
LOG = r"C:\Users\树叶\Downloads\-movies_project-main\-movies_project-main\scripts\douban_fetch_log.json"

PC_UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
         "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
MB_UA = ("Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 "
         "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1")

sess = requests.Session()
sess.headers.update({"User-Agent": MB_UA, "Referer": "https://m.douban.com/", "Accept-Language": "zh-CN,zh;q=0.9"})


def norm(s):
    s = s or ""
    for ch in "《》〈〉「」『』：:·・,，.。!！?？'\"“”‘’()（）[]【】-— ":
        s = s.replace(ch, "")
    s = re.sub(r"第[一二三四五六七八九十\d]+部", "", s)
    return s.strip().lower()


def score(title, year, cand):
    base = difflib.SequenceMatcher(None, norm(title), norm(cand.get("title", ""))).ratio()
    if cand.get("year") and year and str(cand["year"]) == str(year):
        base += 0.12
    if cand.get("_movie"):
        base += 0.05
    return base


def search_mobile(title, year):
    try:
        r = sess.get("https://m.douban.com/rexxar/api/v2/search/subjects",
                     params={"q": title, "type": "movie", "count": 10}, timeout=15)
        if r.status_code != 200:
            return None
        data = r.json() or {}
        if data.get("banned"):
            print("banned:", data["banned"])
            return None
        items = ((data.get("subjects") or {}).get("items")) or []
    except Exception as e:
        print("mobile_error", title, e)
        return None
    best = None
    for it in items:
        t = it.get("target") or {}
        if not t.get("id") or not str(t["id"]).isdigit():
            continue
        t["_movie"] = True
        sc = score(title, year, t)
        if best is None or sc > best[0]:
            best = (sc, {"title": t.get("title"), "year": t.get("year"), "id": t["id"],
                         "img": t.get("cover_url"), "type": "movie"})
    return best


def search_page(title, year):
    """网页搜索页兜底：解析 www.douban.com/search 的结果块"""
    try:
        r = sess.get("https://www.douban.com/search", params={"cat": "1002", "q": title}, timeout=15,
                     headers={"User-Agent": PC_UA, "Referer": "https://movie.douban.com/"})
        if r.status_code != 200:
            return None
        html = r.text
    except Exception as e:
        print("page_error", title, e)
        return None
    best = None
    for b in re.split(r'<div class="result">', html)[1:]:
        sec = re.search(r'class="title">(.*?)</h3>', b, re.S)
        seg = sec.group(1) if sec else b
        anchors = [re.sub(r"<[^>]+>", "", a).strip() for a in re.findall(r"<a[^>]*>(.*?)</a>", seg, re.S)]
        cand_title = next((x for x in anchors if x), "")
        link = re.search(r'url=https%3A%2F%2Fmovie\.douban\.com%2Fsubject%2F(\d+)%2F', b)
        img = re.search(r'https://img\d\.doubanio\.com/view/photo/s_ratio_poster/public/(p\d+\.jpg)', b)
        if not link or not img or not cand_title:
            continue
        year_m = re.search(r'\b(19\d{2}|20\d{2})\b', b)
        cand = {"title": cand_title, "year": year_m.group(1) if year_m else None,
                "id": link.group(1), "img": img.group(1), "type": "movie"}
        sc = score(title, year, cand)
        if best is None or sc > best[0]:
            best = (sc, cand)
    return best


def search_suggest(title, year):
    try:
        r = sess.get("https://movie.douban.com/j/subject_suggest", params={"q": title}, timeout=15,
                     headers={"User-Agent": PC_UA, "Referer": "https://movie.douban.com/"})
        if r.status_code != 200:
            return None
        items = r.json() or []
    except Exception:
        return None
    best = None
    for it in items:
        if not it.get("img"):
            continue
        sc = score(title, year, it)
        if best is None or sc > best[0]:
            best = (sc, it)
    return best


def search(title, year):
    queries = [title]
    main = re.split(r"[：:]", title)[0]
    if main != title and len(main) >= 2:
        queries.append(main)
    best = None
    for q in queries:
        for fn in (search_mobile, search_page, search_suggest):
            cand = fn(q, year)
            if cand:
                if best is None or cand[0] > best[0]:
                    best = cand
                if best[0] >= 0.95:
                    return best
            time.sleep(random.uniform(0.5, 1.0))
    return best


def download(cand, path):
    """优先根据图片 ID 取 1080 宽大图，失败退回签名 URL"""
    img = cand.get("img") or ""
    urls = []
    pid = None
    if re.fullmatch(r"p\d+\.jpg", img):
        pid = img
    else:
        m = re.search(r"/public/(p\d+\.jpg)", img) or re.search(r"/(p\d+\.jpg)", img)
        if m:
            pid = m.group(1)
    if pid:
        for host in ("img9", "img3", "img1", "img2"):
            urls.append(f"https://{host}.doubanio.com/view/photo/l_ratio_poster/public/{pid}")
    if img:
        urls.append(re.sub(r"&imageView2.*$", "", img))
    for u in urls:
        try:
            r = sess.get(u, timeout=25)
            if r.status_code == 200 and len(r.content) > 20000:
                with open(path, "wb") as f:
                    f.write(r.content)
                return True
        except Exception as e:
            print("download_error", e)
        time.sleep(0.4)
    return False


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    conn = pymysql.connect(**DB)
    cur = conn.cursor()
    cur.execute("SELECT id, title, YEAR(release_date) FROM movies WHERE poster_path LIKE 'gen_%' ORDER BY id")
    movies = cur.fetchall()
    if args.limit:
        movies = movies[:args.limit]

    log = {"ok": [], "miss": [], "fail": []}
    t0 = time.time()
    for i, (mid, title, year) in enumerate(movies, 1):
        best = search(title, year)
        if not best or best[0] < 0.72:
            log["miss"].append({"id": mid, "title": title, "score": round(best[0], 3) if best else 0,
                                "cand": best[1].get("title") if best else None})
            print(f"[{i}/{len(movies)}] MISS {title} score={(best[0] if best else 0):.2f}")
            time.sleep(random.uniform(0.6, 1.0))
            continue
        sc, cand = best
        if args.dry_run:
            log["ok"].append({"id": mid, "title": title, "score": round(sc, 3), "db": cand["title"]})
            print(f"[{i}/{len(movies)}] MATCH {title} -> {cand['title']} ({sc:.2f})")
            continue
        fname = f"db_{mid}.jpg"
        path = os.path.join(UPLOAD, fname)
        if download(cand, path):
            cur.execute("UPDATE movies SET poster_path=%s WHERE id=%s", (fname, mid))
            log["ok"].append({"id": mid, "title": title, "score": round(sc, 3), "db": cand["title"], "file": fname})
            print(f"[{i}/{len(movies)}] OK {title} -> {cand['title']} ({sc:.2f})")
        else:
            log["fail"].append({"id": mid, "title": title, "img": cand.get("img")})
            print(f"[{i}/{len(movies)}] FAIL {title}")
        time.sleep(random.uniform(0.7, 1.2))
        if i % 10 == 0:
            conn.commit()
            with open(LOG, "w", encoding="utf-8") as f:
                json.dump(log, f, ensure_ascii=False, indent=1)

    conn.commit()
    with open(LOG, "w", encoding="utf-8") as f:
        json.dump(log, f, ensure_ascii=False, indent=1)
    print(f"done ok={len(log['ok'])} miss={len(log['miss'])} fail={len(log['fail'])} "
          f"time={time.time() - t0:.0f}s")
    print("miss:", [(m["title"], m["score"]) for m in log["miss"]][:25])
    conn.close()


if __name__ == "__main__":
    main()
