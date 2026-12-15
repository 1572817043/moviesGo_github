"""从豆瓣移动端接口抓取真实影评/短评，灌入影迷圈。

用法：
    python scripts/seed_forum.py --movies 60 --posts 4 --comments 20 --apply

数据来源：豆瓣 rexxar API（m.douban.com），只取公开的影评摘要与短评，
作者昵称一并保留；帖子统一挂在占位账号下，用 author_name 展示真实昵称。
重复执行会跳过已导入的影片（source='douban'）。
"""
import argparse
import json
import os
import random
import re
import time
from datetime import datetime, timedelta

import pymysql
import requests

API = "https://m.douban.com/rexxar/api/v2"
HEADERS = {"Referer": "https://m.douban.com/"}
UAS = [
    "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 "
    "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1",
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) "
    "Chrome/124.0.0.0 Mobile Safari/537.36",
    "Mozilla/5.0 (iPhone; CPU iPhone OS 16_6 like Mac OS X) AppleWebKit/605.1.15 "
    "(KHTML, like Gecko) Version/16.6 Mobile/15E148 Safari/604.1",
]
DB = dict(host="127.0.0.1", user="root", password="a1572817043", database="movie_db", charset="utf8mb4")


def fetch(path, params):
    for attempt in range(4):
        headers = dict(HEADERS, **{"User-Agent": random.choice(UAS)})
        try:
            resp = requests.get(API + path, params=params, headers=headers, timeout=20)
            if resp.status_code == 200:
                return resp.json()
            print(f"  HTTP {resp.status_code}，重试 {attempt + 1}", flush=True)
            if resp.status_code == 403:
                time.sleep(12 * (attempt + 1))
                continue
        except Exception as exc:
            print(f"  请求失败：{exc}", flush=True)
        time.sleep(1.5 * (attempt + 1))
    return None


def clean(text, limit):
    if not text:
        return ""
    value = re.sub(r"<[^>]+>", "", str(text))
    value = value.replace("\r", "\n").replace("\u3000", " ")
    value = re.sub(r"\n{3,}", "\n\n", value)
    value = re.sub(r"[ \t]{2,}", " ", value).strip()
    if len(value) > limit:
        value = value[:limit].rstrip() + "…"
    return value


def parse_time(value):
    try:
        return datetime.strptime(value, "%Y-%m-%d %H:%M:%S")
    except Exception:
        return None


def subject_id(poster_path):
    match = re.match(r"douban_(\d+)\.jpg$", poster_path or "")
    return match.group(1) if match else None


def load_movies(conn):
    with conn.cursor() as cur:
        cur.execute("SELECT id, title, release_date, poster_path FROM movies ORDER BY id DESC")
        return cur.fetchall()


def normalize(text):
    return re.sub(r"[\s:：·・\-—()（）]", "", str(text or "")).lower()


def resolve_subject(title, release_date, poster, pause):
    """优先用海报文件名里的豆瓣 id，没有就按片名+年份搜索，宁缺毋滥"""
    sid = subject_id(poster)
    if sid:
        return sid
    data = fetch("/search/movie", {"q": title, "count": 5})
    time.sleep(pause)
    year = release_date.year if release_date else 0
    for item in (data or {}).get("items") or []:
        target = item.get("target") or {}
        if normalize(target.get("title")) != normalize(title):
            continue
        found_year = int(target.get("year") or 0)
        if year and found_year and abs(found_year - year) > 1:
            continue
        return str(target.get("id"))
    return None


def imported_movies(conn):
    with conn.cursor() as cur:
        cur.execute("SELECT DISTINCT movie_id FROM forum_post WHERE source = 'douban' AND movie_id IS NOT NULL")
        return {row[0] for row in cur.fetchall()}


def placeholder_user(conn):
    with conn.cursor() as cur:
        cur.execute("SELECT id FROM users WHERE name = '豆瓣影迷' LIMIT 1")
        row = cur.fetchone()
        if row:
            return row[0]
        cur.execute("INSERT INTO users (name, role, member_level, total_spent, create_time) "
                    "VALUES ('豆瓣影迷', 'user', 'normal', 0, NOW())")
        return cur.lastrowid


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--movies", type=int, default=60, help="最多导入多少部影片")
    parser.add_argument("--posts", type=int, default=4, help="每部影片取几篇影评作为帖子")
    parser.add_argument("--comments", type=int, default=20, help="每部影片取多少条短评作为评论")
    parser.add_argument("--apply", action="store_true", help="真正写库；不加只打印预览")
    parser.add_argument("--sleep", type=float, default=0.7, help="每次请求间隔秒数")
    args = parser.parse_args()

    conn = pymysql.connect(**DB)
    owner = placeholder_user(conn)
    done = imported_movies(conn)
    movies = [m for m in load_movies(conn) if m[0] not in done]
    random.shuffle(movies)

    stats = {"movies": 0, "posts": 0, "comments": 0}
    for index, (movie_id, title, release_date, poster) in enumerate(movies[: args.movies], 1):
        sid = resolve_subject(title, release_date, poster, args.sleep)
        if not sid:
            print(f"[{index}] 《{title}》 未匹配到豆瓣条目，跳过", flush=True)
            continue
        print(f"[{index}/{min(len(movies), args.movies)}] 《{title}》 douban={sid}", flush=True)
        interests = fetch(f"/movie/{sid}/interests",
                          {"count": args.comments, "start": 0, "order_by": "hot", "for_mobile": 1})
        time.sleep(args.sleep)
        reviews = fetch(f"/movie/{sid}/reviews",
                        {"count": args.posts + 2, "start": 0, "order_by": "hot", "for_mobile": 1})
        time.sleep(args.sleep)

        review_rows = []
        for item in (reviews or {}).get("reviews") or []:
            body = clean(item.get("abstract"), 900)
            review_title = clean(item.get("title"), 60)
            if len(body) < 30 or len(review_title) < 2:
                continue
            author = clean((item.get("user") or {}).get("name"), 20) or "豆瓣用户"
            created = parse_time(item.get("create_time")) or datetime.now() - timedelta(days=random.randint(1, 60))
            review_rows.append({"title": review_title, "content": body, "author": author, "time": created})
            if len(review_rows) >= args.posts:
                break

        comment_rows = []
        seen = set()
        for item in (interests or {}).get("interests") or []:
            body = clean(item.get("comment"), 300)
            if len(body) < 4 or body in seen:
                continue
            seen.add(body)
            author = clean((item.get("user") or {}).get("name"), 20) or "豆瓣用户"
            created = parse_time(item.get("create_time")) or datetime.now() - timedelta(days=random.randint(1, 30))
            comment_rows.append({"content": body, "author": author, "time": created})

        if not review_rows or not comment_rows:
            print("  跳过：影评或短评不足", flush=True)
            continue

        # 短评按顺序分配给影评；帖子时间取影评与第一条评论中较早者再往前挪
        buckets = [[] for _ in review_rows]
        for i, row in enumerate(comment_rows):
            buckets[i % len(buckets)].append(row)

        if not args.apply:
            print(f"  预览：{len(review_rows)} 帖 / {len(comment_rows)} 评论，例：{review_rows[0]['title']}")
            stats["movies"] += 1
            stats["posts"] += len(review_rows)
            stats["comments"] += len(comment_rows)
            continue

        with conn.cursor() as cur:
            for i, review in enumerate(review_rows):
                bucket = buckets[i]
                earliest = min([review["time"]] + [c["time"] for c in bucket]) if bucket else review["time"]
                post_time = earliest - timedelta(minutes=random.randint(5, 90))
                images = json.dumps(["movie_uploads/" + poster], ensure_ascii=False) if i == 0 else "[]"
                cur.execute("""
                    INSERT INTO forum_post
                        (user_id, author_name, movie_id, title, content, images,
                         like_count, comment_count, status, source, create_time, update_time)
                    VALUES (%s, %s, %s, %s, %s, %s, 0, %s, 1, 'douban', %s, %s)
                """, (owner, review["author"], movie_id, review["title"], review["content"], images,
                      len(bucket), post_time, post_time))
                post_id = cur.lastrowid
                stats["posts"] += 1
                for j, comment in enumerate(bucket):
                    comment_time = max(comment["time"], post_time + timedelta(minutes=3 + j * 7))
                    cur.execute("""
                        INSERT INTO forum_comment
                            (post_id, user_id, author_name, parent_id, reply_to_user_id, reply_to_comment_id,
                             content, like_count, status, create_time)
                        VALUES (%s, %s, %s, NULL, NULL, NULL, %s, 0, 1, %s)
                    """, (post_id, owner, comment["author"], comment["content"], comment_time))
                    stats["comments"] += 1
            conn.commit()
        stats["movies"] += 1
        print(f"  写入 {len(review_rows)} 帖 / {len(comment_rows)} 评论", flush=True)

    conn.close()
    print(f"完成：{stats['movies']} 部影片，{stats['posts']} 帖，{stats['comments']} 条评论")
    if not args.apply:
        print("（预览模式，未写库；加 --apply 执行）")


if __name__ == "__main__":
    main()
