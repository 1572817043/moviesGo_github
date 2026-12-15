# -*- coding: utf-8 -*-
"""
推荐算法离线评估（留一法）。

对每个用户随机留出若干部「看过且评分 >= 4」的影片，把它从历史中移除，
再看它是否进入 Top-N。对比四种打分模式：

    popular  只用热度
    content  只用类型偏好
    item_cf  只用物品协同过滤
    hybrid   五路信号融合（生产默认）

指标：HitRate@N、NDCG@N、覆盖率、类型多样性、平均耗时。
"""
import json
import math
import os
import random
import statistics
import time
from datetime import datetime

import pymysql
import requests

BASE = os.environ.get("MOVIE_API", "http://localhost:8080")
DB = dict(host="localhost", user="root", password="a1572817043", database="movie_db", charset="utf8mb4")
MODES = ["popular", "content", "user_cf", "item_cf", "hybrid"]
NAMES = {"popular": "热度榜", "content": "内容偏好", "user_cf": "用户CF", "item_cf": "物品CF", "hybrid": "混合（生产）"}
K = 8


def connect():
    return pymysql.connect(**DB)


def pick_cases(conn, user_limit=40, holds_per_user=3, seed=20261119):
    random.seed(seed)
    cur = conn.cursor()
    cur.execute("""
        SELECT user_id, COUNT(*) AS n
        FROM watch_history
        WHERE rating >= 4
        GROUP BY user_id
        HAVING n >= 8
        ORDER BY user_id
    """)
    users = [r[0] for r in cur.fetchall()]
    random.shuffle(users)
    users = users[:user_limit]

    cases = []
    for uid in users:
        cur.execute("""
            SELECT movie_id, rating, watched_at
            FROM watch_history
            WHERE user_id = %s AND rating >= 4
        """, (uid,))
        rows = list(cur.fetchall())
        random.shuffle(rows)
        for movie_id, rating, watched_at in rows[:holds_per_user]:
            cases.append({"userId": uid, "movieId": movie_id,
                          "rating": rating,
                          "watchedAt": str(watched_at)})
    cur.close()
    return cases


def call_eval(session, case, mode):
    started = time.perf_counter()
    r = session.get(f"{BASE}/api/recommendations/eval",
                    params={"userId": case["userId"], "holdout": case["movieId"],
                            "limit": K, "mode": mode}, timeout=20)
    elapsed = (time.perf_counter() - started) * 1000
    data = r.json().get("data") or []
    return [x["movieId"] for x in data], [x for x in data], elapsed


def primary_genre(movie):
    genre = movie.get("genre") or ""
    return genre.split(",")[0].strip() or "未分类"


def evaluate(session, cases, movie_by_id):
    results = {}
    for mode in MODES:
        hits, ndcgs, latencies = 0, [], []
        recommended, genre_div = set(), []
        for case in cases:
            ids, items, elapsed = call_eval(session, case, mode)
            latencies.append(elapsed)
            recommended.update(ids)
            if items:
                genre_div.append(len({primary_genre(movie_by_id.get(x['movieId'], {})) for x in items}) / len(items))
            if case["movieId"] in ids:
                hits += 1
                rank = ids.index(case["movieId"]) + 1
                ndcgs.append(1.0 / math.log2(rank + 1))
            else:
                ndcgs.append(0.0)
        results[mode] = {
            "hitRate": hits / len(cases),
            "ndcg": sum(ndcgs) / len(cases),
            "coverage": len(recommended) / max(1, len(movie_by_id)),
            "genreDiversity": statistics.mean(genre_div) if genre_div else 0,
            "avgMs": statistics.mean(latencies),
        }
    return results


def main():
    conn = connect()
    cases = pick_cases(conn)
    cur = conn.cursor()
    cur.execute("SELECT id, title, genre FROM movies")
    movie_by_id = {r[0]: {"title": r[1], "genre": r[2]} for r in cur.fetchall()}
    cur.close()
    conn.close()

    s = requests.Session()
    login = s.post(f"{BASE}/api/auth/login", data={"name": "Admin", "password": "123456"})
    if login.json().get("code") != 200:
        raise SystemExit("管理员登录失败：" + login.text[:200])

    print(f"评估样本：{len(cases)} 条留出记录，覆盖 {len({c['userId'] for c in cases})} 个用户，K={K}")
    results = evaluate(s, cases, movie_by_id)

    print("\n| 模式 | HitRate@8 | NDCG@8 | 覆盖率 | 类型多样性 | 平均耗时 |")
    print("|---|---|---|---|---|---|")
    for mode in MODES:
        r = results[mode]
        print(f"| {NAMES[mode]} | {r['hitRate']:.3f} | {r['ndcg']:.3f} | "
              f"{r['coverage']:.1%} | {r['genreDiversity']:.2f} | {r['avgMs']:.1f} ms |")

    payload = {
        "generatedAt": datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
        "k": K,
        "cases": len(cases),
        "users": len({c["userId"] for c in cases}),
        "results": results,
    }
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "recommend_eval.json")
    with open(out, "w", encoding="utf-8") as f:
        json.dump(payload, f, ensure_ascii=False, indent=2)
    print("\n已写入", out)


if __name__ == "__main__":
    main()
