# -*- coding: utf-8 -*-
"""全业务冒烟测试：用户端全流程 + 管理端 + AI 接口 + 边界条件。

用法：python scripts/smoke_business.py
输出：每项 PASS/FAIL + 结尾 bug 清单摘要。所有写操作用随机测试账号，不污染演示数据
（测试订单最后会取消掉；评论会删除）。
"""
import os
import random
import string
import sys
import time
from datetime import datetime

import requests

BASE = os.environ.get("MOVIE_API", "http://localhost:8080")
FE = os.environ.get("MOVIE_FE", "http://localhost:5173")

results = []


def check(name, ok, detail=""):
    results.append((name, None if ok is None else bool(ok), str(detail)[:200]))
    mark = "PASS" if ok else "FAIL"
    print(f"[{mark}] {name}" + (f"  -> {str(detail)[:160]}" if (detail and not ok) else ""))


def rand(n=6):
    return "".join(random.choices(string.ascii_lowercase + string.digits, k=n))


def main():
    created_orders = []
    aux_users = []
    s = requests.Session()  # 用户会话
    admin = requests.Session()  # 管理员会话
    # 提前登录管理员（第 4 节"运营兜底支付"就要用）
    admin.post(f"{BASE}/api/auth/login", data={"name": "Admin", "password": "123456"})

    # ---------- 1. 认证 ----------
    uname = "smoke_" + rand()
    r = s.post(f"{BASE}/api/auth/register", data={"name": uname, "password": "Test123456", "email": f"{uname}@test.com"})
    check("注册新用户", r.status_code == 200 and r.json().get("code") == 200, r.text)

    r = s.post(f"{BASE}/api/auth/login", data={"name": uname, "password": "wrongpass"})
    check("错误密码登录被拒", r.json().get("code") != 200, r.text)

    r = s.post(f"{BASE}/api/auth/login", data={"name": uname, "password": "Test123456"})
    check("正确密码登录", r.json().get("code") == 200, r.text)
    r = s.get(f"{BASE}/api/auth/me")
    check("会话 /auth/me", r.json().get("code") == 200 and (r.json().get("data") or {}).get("name") == uname, r.text)
    uid = (r.json().get("data") or {}).get("id")

    # ---------- 2. 浏览 ----------
    # 用「正在热映」的影片测后续下单，已下映影片没有场次
    r = s.get(f"{BASE}/api/movies", params={"page": 1, "size": 10, "status": "showing"})
    movies = (r.json().get("data") or {}).get("records") or []
    check("电影列表分页（正在热映）", len(movies) > 0, r.text)
    if not movies:
        r = s.get(f"{BASE}/api/movies", params={"page": 1, "size": 10})
        movies = (r.json().get("data") or {}).get("records") or []
    mid = movies[0]["id"]

    r = s.get(f"{BASE}/api/movies/{mid}")
    check("电影详情", r.json().get("code") == 200, r.text)
    r = s.get(f"{BASE}/api/genres")
    check("类型列表", r.json().get("code") == 200, r.text)

    # ---------- 3. 场次与座位 ----------
    r = s.get(f"{BASE}/api/screenings", params={"movieId": mid, "page": 1, "size": 50})
    records = (r.json().get("data") or {}).get("records") or []
    now = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
    future = [x for x in records if x.get("startTime", "") > now]
    check("场次查询（含远期）", len(records) > 0 and len(future) > 0, f"records={len(records)} future={len(future)}")
    # 取未开场场次测下单/取消（开场后的场次业务上禁止下单后取消，会误报失败）
    upcoming = [x for x in records if x.get("startTime", "") > now]
    sid = (upcoming or records)[0]["id"]

    r = s.get(f"{BASE}/api/orders/screening/{sid}/seats")
    data = r.json().get("data")
    check("座位占用接口（返回已占列表，可未登录访问）",
          r.json().get("code") == 200 and isinstance(data, list), r.text[:200])

    # 用 AI 座位图接口选座位：能看到 sold/locked（pending 锁定）双状态，重跑不会撞旧数据
    r = s.get(f"{BASE}/api/ai/agent/seatmap/{sid}", params={"count": 2})
    seatmap = r.json().get("data") or {}
    allseats = seatmap.get("seats") or []
    freelist = [x["label"] for x in allseats if x.get("status") == "free"]
    check("座位图接口（free/sold/locked 三态）", len(freelist) > 4, f"free={len(freelist)}")
    pool = freelist[:8]
    if len(pool) >= 6:
        pick, free2, free3 = pool[:2], pool[2:4], pool[4:6]
    else:
        pick = freelist[:2]
        free2 = freelist[2:4]
        free3 = freelist[4:6]

    # ---------- 4. 下单 / 防超卖 / 支付 ----------
    r = s.post(f"{BASE}/api/orders", json={"screeningId": sid, "seatNumbers": pick})
    ok_order = r.json().get("code") == 200
    order = r.json().get("data") or {}
    oid = order.get("id")
    if oid:
        created_orders.append(oid)
    check("下单（两座）", ok_order, r.text)
    rec = next((x for x in records if x.get("id") == sid), {})
    expect_total = float(rec.get("price") or 0) * len(pick)
    check("订单总价=场次价×张数", ok_order and abs(float(order.get("totalPrice") or 0) - expect_total) < 0.01,
          f"total={order.get('totalPrice')} expect={expect_total}")

    r2 = s.post(f"{BASE}/api/orders", json={"screeningId": sid, "seatNumbers": pick})
    check("同座位重复下单被拒（防超卖）", r2.json().get("code") != 200, r2.text)

    r = s.post(f"{BASE}/api/payment/pay/{oid}")
    check("支付自己的订单", r.json().get("code") == 200, r.text)

    r = s.post(f"{BASE}/api/payment/pay/{oid}")
    check("重复支付被拒（状态校验）", r.json().get("code") != 200, r.text)

    # 普通用户直接改订单状态（曾经的越权漏洞）应被拒
    r = s.put(f"{BASE}/api/orders/{oid}", json={"status": "completed"})
    check("普通用户改订单状态被拒", r.json().get("code") == 403, r.text)

    # 支付别人的订单：普通用户被拒，管理员放行（运营兜底）
    r = s.post(f"{BASE}/api/orders", json={"screeningId": sid, "seatNumbers": free2})
    oid2 = (r.json().get("data") or {}).get("id")
    if oid2:
        uname2 = "smoke_" + rand()
        s.post(f"{BASE}/api/auth/register", data={"name": uname2, "password": "Test123456", "email": f"{uname2}@test.com"})
        s.post(f"{BASE}/api/auth/login", data={"name": uname2, "password": "Test123456"})
        me2 = s.get(f"{BASE}/api/auth/me").json().get("data") or {}
        if me2.get("id"):
            aux_users.append(me2["id"])
        if oid2:
            created_orders.append(oid2)
        r = s.post(f"{BASE}/api/payment/pay/{oid2}")
        check("普通用户支付他人订单被拒", r.json().get("code") == 403, r.text)
        # 切回第一个测试用户，让管理员支付其订单
        s.post(f"{BASE}/api/auth/login", data={"name": uname, "password": "Test123456"})
        r = admin.post(f"{BASE}/api/payment/pay/{oid2}")
        check("admin 支付他人订单（允许，运营兜底）", r.json().get("code") == 200, r.text)
    else:
        check("支付他人订单两用例", False, "二单未创建成功")

    r = s.get(f"{BASE}/api/orders/my")
    my = (r.json().get("data") or {}).get("records") or []
    check("我的订单列表", any(x.get("id") == oid for x in my), f"orders={[x.get('id') for x in my][:5]}")

    # 下一个可取消的新订单（pending）测试取消
    if len(free3) == 2:
        r = s.post(f"{BASE}/api/orders", json={"screeningId": sid, "seatNumbers": free3})
        oid3 = (r.json().get("data") or {}).get("id")
        if oid3:
            created_orders.append(oid3)
            r = s.put(f"{BASE}/api/orders/{oid3}/cancel")
            check("取消待支付订单", r.json().get("code") == 200, r.text)
            r = s.get(f"{BASE}/api/orders/{oid3}")
            check("取消后状态=cancelled", (r.json().get("data") or {}).get("status") == "cancelled", r.text)
        else:
            check("取消待支付订单", False, "三单未创建成功")
    else:
        check("取消待支付订单", None, "空座不足，跳过")

    # 已开场场次不可下单
    past = []
    for m in movies[:6]:
        rr = s.get(f"{BASE}/api/screenings", params={"movieId": m["id"], "size": 10})
        past += [x for x in ((rr.json().get("data") or {}).get("records") or [])
                 if x.get("startTime", "") < now]
    if past:
        r = s.post(f"{BASE}/api/orders", json={"screeningId": past[0]["id"], "seatNumbers": ["1排1座"]})
        check("已开场场次不可下单", r.json().get("code") != 200, r.text)
    else:
        check("已开场场次不可下单", None, "无已开场场次，跳过")

    # 非法座位号被拒
    r = s.post(f"{BASE}/api/orders", json={"screeningId": sid, "seatNumbers": ["99排99座"]})
    check("非法座位号被拒", r.json().get("code") == 400, r.text)

    # ---------- 5. 评论 ----------
    r = s.post(f"{BASE}/api/reviews", json={"movieId": mid, "rating": 5, "content": "冒烟测试评论 " + rand()})
    rv = r.json()
    check("发表评论", rv.get("code") == 200, r.text)
    rid = (rv.get("data") or {}).get("id")
    r = s.get(f"{BASE}/api/reviews", params={"movieId": mid, "page": 1, "size": 5})
    check("评论列表", r.json().get("code") == 200 and len((r.json().get("data") or {}).get("records") or []) > 0, r.text)
    r = s.get(f"{BASE}/api/reviews/stats/{mid}")
    check("评论统计", r.json().get("code") == 200, r.text)
    if rid:
        r = s.delete(f"{BASE}/api/reviews/{rid}")
        check("删除自己的评论", r.json().get("code") == 200, r.text)

    # ---------- 6. 收藏 ----------
    r = s.post(f"{BASE}/api/favorites/{mid}")
    check("添加收藏", r.json().get("code") == 200, r.text)
    r = s.get(f"{BASE}/api/favorites/{mid}/check")
    check("收藏状态检查", r.json().get("data") is True, r.text)
    r = s.get(f"{BASE}/api/favorites")
    check("收藏列表", any((x or {}).get("id") == mid for x in (r.json().get("data") or {}).get("records") or []), r.text)
    r = s.delete(f"{BASE}/api/favorites/{mid}")
    check("取消收藏", r.json().get("code") == 200, r.text)

    # ---------- 6.5 推荐与观影记录 ----------
    r = s.get(f"{BASE}/api/recommendations", params={"limit": 8})
    recs = r.json().get("data") or []
    check("推荐列表", r.json().get("code") == 200 and len(recs) > 0 and recs[0].get("reason"),
          f"items={len(recs)}")
    check("推荐带匹配度", all(isinstance(x.get("score"), (int, float)) and x["score"] > 0 for x in recs), str(recs[:2]))

    r = s.post(f"{BASE}/api/watch-history", json={"movieId": mid, "rating": 5, "favorite": 1})
    check("标记已看", r.json().get("code") == 200, r.text)
    watched_ids = [mid]
    for m in movies[1:3]:
        s.post(f"{BASE}/api/watch-history", json={"movieId": m["id"], "rating": 4})
        watched_ids.append(m["id"])

    r = s.get(f"{BASE}/api/watch-history/my")
    my = (r.json().get("data") or {}).get("records") or []
    mine = next((x for x in my if x.get("movieId") == mid), None)
    check("观影记录列表", mine is not None, f"records={len(my)}")
    check("记录含评分与收藏", mine and mine.get("rating") == 5 and mine.get("favorite") == 1, str(mine))

    r = s.get(f"{BASE}/api/watch-history/stats")
    st = r.json().get("data") or {}
    check("观影统计", st.get("total", 0) >= 1 and bool(st.get("topGenres")), str(st)[:160])

    r = s.get(f"{BASE}/api/recommendations", params={"limit": 30})
    check("推荐已排除看过的片", all(x.get("movieId") not in watched_ids for x in (r.json().get("data") or [])), r.text[:120])

    if mine:
        r = s.put(f"{BASE}/api/watch-history/{mine['id']}", json={"rating": 4})
        check("修改评分", r.json().get("code") == 200, r.text)
        r = admin.put(f"{BASE}/api/watch-history/{mine['id']}", json={"rating": 1})
        check("他人记录不可修改", r.json().get("code") == 403, r.text)
        r = s.delete(f"{BASE}/api/watch-history/{mine['id']}")
        check("删除观影记录", r.json().get("code") == 200, r.text)

    # ---------- 7. 未登录边界 ----------
    anon = requests.Session()
    r = anon.post(f"{BASE}/api/orders", json={"screeningId": sid, "seatNumbers": ["9排9座"]})
    check("未登录下单被拒", r.json().get("code") != 200, r.text)

    # ---------- 8. 管理端 ----------
    r = admin.post(f"{BASE}/api/auth/login", data={"name": "Admin", "password": "123456"})
    check("管理员登录", r.json().get("code") == 200, r.text)
    for ep, params in [("/api/admin/stats", {}), ("/api/admin/order-trend", {}),
                       ("/api/admin/movie-revenue", {}), ("/api/admin/today-data", {}),
                       ("/api/orders/admin", {"page": 1, "size": 10}),
                       ("/api/operation-logs", {"page": 1, "size": 10}),
                       ("/api/users", {"page": 1, "size": 10})]:
        r = admin.get(BASE + ep, params=params)
        check(f"管理端 {ep}", r.json().get("code") == 200, r.text[:160])

    # 非管理员访问管理接口
    r = s.get(f"{BASE}/api/admin/stats")
    check("普通用户访问管理接口被拒", r.json().get("code") != 200, r.text)

    # ---------- 9. AI 接口 ----------
    r = s.post(f"{BASE}/api/ai/qa", json={"question": "退票要收手续费吗"})
    check("AI 规则问答", r.json().get("code") == 200, r.text[:200])
    r = s.get(f"{BASE}/api/ai/sentiment/{mid}")
    check("AI 情感分析", r.json().get("code") == 200, r.text[:200])
    r = s.get(f"{BASE}/api/ai/sentiment/overview")
    check("AI 情感总览", r.json().get("code") == 200, r.text[:200])
    r = s.get(f"{BASE}/api/ai/agent/history", params={"sessionId": "smoke", "limit": 5})
    check("AI 对话历史", r.json().get("code") == 200, r.text[:200])
    # 限流（购票助手 12 次/分钟；这里发一串只验证 429 会出现在某次）
    hit429 = False
    for _ in range(22):
        rr = s.post(f"{BASE}/api/ai/qa", json={"question": "vip有优惠吗"})
        if rr.json().get("code") == 429:
            hit429 = True
            break
    check("限流 429 触发", hit429, "连续 22 次未触发限流")

    # ---------- 10. 前端页面渲染 ----------
    for path in ["/", "/login", "/register", "/movies", f"/detail/{mid}", "/seat/{sid}"]:
        try:
            r = requests.get(FE + path, timeout=10)
            check(f"前端 {path}", r.status_code == 200, f"HTTP {r.status_code}")
        except Exception as e:
            check(f"前端 {path}", False, e)

    # ---------- 清理测试数据 ----------
    try:
        r = s.get(f"{BASE}/api/watch-history/my", params={"size": 100})
        for x in ((r.json().get("data") or {}).get("records") or []):
            s.delete(f"{BASE}/api/watch-history/{x['id']}")
        r = s.get(f"{BASE}/api/favorites", params={"size": 100})
        for x in ((r.json().get("data") or {}).get("records") or []):
            s.delete(f"{BASE}/api/favorites/{x['id']}")
        for o in created_orders:
            s.put(f"{BASE}/api/orders/{o}/cancel")   # 先取消回补座位
            admin.delete(f"{BASE}/api/orders/{o}")
        for u in aux_users:
            admin.delete(f"{BASE}/api/users/{u}")
        if uid:
            admin.delete(f"{BASE}/api/users/{uid}")
    except Exception:
        pass

    # ---------- 汇总 ----------
    print("\n" + "=" * 60)
    fails = [x for x in results if x[1] is False]
    skips = [x for x in results if x[1] is None]
    print(f"共 {len(results)} 项：通过 {len(results) - len(fails) - len(skips)}，失败 {len(fails)}，跳过 {len(skips)}")
    if fails:
        print("\n失败项：")
        for name, _, detail in fails:
            print(f"  - {name}: {detail}")
    return 1 if fails else 0


if __name__ == "__main__":
    t0 = time.time()
    code = main()
    print(f"\n耗时 {time.time() - t0:.1f}s")
    sys.exit(code)
