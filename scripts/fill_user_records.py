# -*- coding: utf-8 -*-
"""
补齐用户行为数据：
1. 清理 smoke_* 测试账号
2. 给记录过少的用户补到 20-30 条（按随机偏好加权选片）
3. 让每个有记录的用户至少 3 条收藏（优先 4-5 星）
4. favorites 表与 watch_history.favorite 全量对齐
保留 NewUser 为空（冷启动演示），Admin 不造个人记录。
"""
import random
from datetime import datetime, timedelta

import pymysql

DB = dict(host="localhost", user="root", password="a1572817043", database="movie_db", charset="utf8mb4")
random.seed(20261119)
SKIP = {"Admin", "NewUser"}

conn = pymysql.connect(**DB, autocommit=False)
cur = conn.cursor()

# 1. 清理冒烟账号
cur.execute("DELETE FROM watch_history WHERE user_id IN (SELECT id FROM users WHERE name LIKE 'smoke\\_%')")
cur.execute("DELETE FROM favorites WHERE user_id IN (SELECT id FROM users WHERE name LIKE 'smoke\\_%')")
cur.execute("DELETE FROM orders WHERE user_id IN (SELECT id FROM users WHERE name LIKE 'smoke\\_%')")
cur.execute("DELETE FROM users WHERE name LIKE 'smoke\\_%'")
print("cleaned_smoke_users", cur.rowcount)

# 2. 基础数据
cur.execute("SELECT id, name FROM users")
users = cur.fetchall()
cur.execute("SELECT id, genre FROM movies")
movies = cur.fetchall()
movie_genres = {m[0]: set((m[1] or "").split(",")) - {""} for m in movies}
all_ids = [m[0] for m in movies]
cur.execute("SELECT name FROM genres")
genres = [r[0] for r in cur.fetchall()]

cur.execute("SELECT user_id, movie_id, rating, favorite FROM watch_history")
rows = cur.fetchall()
by_user = {}
for uid, mid, rating, fav in rows:
    by_user.setdefault(uid, []).append((mid, rating, fav))

base_time = datetime(2026, 11, 19, 20, 0, 0)
added_rec, added_fav = 0, 0

for uid, name in users:
    if name in SKIP:
        continue
    mine = by_user.get(uid, [])
    watched = {m for m, _, _ in mine}
    target = random.randint(20, 30)
    if len(mine) < target:
        # 偏好：先看历史，历史为空则随机 3 个类型
        pref_count = {}
        for mid, rating, _ in mine:
            for g in movie_genres.get(mid, set()):
                pref_count[g] = pref_count.get(g, 0) + (rating or 3)
        if pref_count:
            pref = sorted(pref_count, key=pref_count.get, reverse=True)[:3]
        else:
            pref = []
        while len(pref) < 3:
            g = random.choice(genres)
            if g not in pref:
                pref.append(g)
        primary, secondary = set(pref[:2]), pref[2]
        weights = []
        for mid in all_ids:
            if mid in watched:
                weights.append(0)
                continue
            gs = movie_genres[mid]
            weights.append(4.0 if gs & primary else (1.8 if secondary in gs else 0.35))
        need = target - len(mine)
        cand = [m for m in all_ids if m not in watched]
        picked = set()
        guard = 0
        while len(picked) < min(need, len(cand)) and guard < 500:
            guard += 1
            mid = random.choices(cand, weights=[weights[all_ids.index(m)] for m in cand], k=1)[0]
            picked.add(mid)
        new_rows = []
        for mid in picked:
            gs = movie_genres[mid]
            if gs & primary:
                rating = random.choices([5, 4, 3], weights=[5, 4, 1])[0]
            elif secondary in gs:
                rating = random.choices([5, 4, 3], weights=[2, 4, 2])[0]
            else:
                rating = random.choices([4, 3, 2, 1], weights=[1, 4, 4, 1])[0]
            fav = 1 if rating >= 4 and random.random() < 0.22 else 0
            dt = base_time - timedelta(days=random.randint(1, 520), hours=random.randint(0, 10))
            new_rows.append((uid, mid, rating, fav, dt.strftime("%Y-%m-%d %H:%M:%S"), "online"))
        if new_rows:
            cur.executemany(
                "INSERT IGNORE INTO watch_history(user_id,movie_id,rating,favorite,watched_at,source) "
                "VALUES(%s,%s,%s,%s,%s,%s)", new_rows)
            added_rec += len(new_rows)
            by_user.setdefault(uid, []).extend([(m, r, f) for m, r, f, _, _ in
                                                [(x[1], x[2], x[3], 0, 0) for x in new_rows]])

# 3. 每人至少 3 条收藏
cur.execute("""SELECT user_id, COUNT(*) FROM watch_history WHERE favorite=1 GROUP BY user_id""")
fav_cnt = dict(cur.fetchall())
for uid, name in users:
    if name in SKIP:
        continue
    mine = [(m, r) for m, r, f in by_user.get(uid, []) if r]
    if len(mine) <= 3:
        continue
    need = 3 - fav_cnt.get(uid, 0)
    if need <= 0:
        continue
    # 优先 5 星、其次 4 星，且未收藏的
    cur.execute("SELECT id FROM watch_history WHERE user_id=%s AND favorite=0 AND rating>=4 ORDER BY rating DESC, RAND() LIMIT %s",
                (uid, need))
    ids = [r[0] for r in cur.fetchall()]
    if ids:
        cur.executemany("UPDATE watch_history SET favorite=1 WHERE id=%s", [(i,) for i in ids])
        added_fav += len(ids)

# 4. 对齐 favorites 表
cur.execute("DELETE FROM favorites")
cur.execute("INSERT INTO favorites(user_id, movie_id, create_time) "
            "SELECT user_id, movie_id, watched_at FROM watch_history WHERE favorite=1")
print("added_records", added_rec, "promoted_favorites", added_fav, "favorites_synced", cur.rowcount)

conn.commit()

# 5. 验收
cur.execute("""SELECT u.name, COUNT(w.id) c, COALESCE(SUM(w.favorite),0) f
               FROM users u LEFT JOIN watch_history w ON w.user_id=u.id
               GROUP BY u.id,u.name""")
rows = cur.fetchall()
no_rec = [r[0] for r in rows if r[1] == 0]
few_fav = [(r[0], r[2]) for r in rows if 0 < r[1] and r[2] < 3]
print("users_total", len(rows))
print("no_records", no_rec)
print("few_favorites", few_fav)
cur.execute("SELECT COUNT(*) FROM watch_history")
print("watch_rows", cur.fetchone()[0])
cur.execute("SELECT COUNT(*) FROM favorites")
print("favorites_rows", cur.fetchone()[0])
conn.close()
