#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
批量生成影评数据（答辩演示用）

目标：211 部影片每部 20–31 条评论，总量约 5000 条，覆盖全部片库。
- 已有评论保留，按 (user_id, movie_id) 去重，不覆盖人工数据
- 评分与情感一致：好评 4–5 星、中评 3 星、差评 1–2 星
- 文案按影片主类型挑细节，避免所有片都是“很好看”
- 上映中的影片集中在近 90 天，老片分散在过去两年

用法：
    python scripts/seed_reviews.py            # 生成
    python scripts/seed_reviews.py --dry-run  # 只打印统计，不写库
"""

import argparse
import os
import random
import re
import sys
from datetime import datetime, timedelta

import pymysql

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# 每种类型的好评细节 / 槽点，避免跨类型串味
GENRE_DETAIL = {
    "科幻": (["太空舱的质感很真实", "时间线居然没崩", "最后的反转接住了", "配乐一起鸡皮疙瘩", "设定自洽得难得"],
             ["中段解释太多", "科学设定经不起推敲", "感情戏有点尬", "第三幕明显赶工"]),
    "动作": (["打戏拳拳到肉", "追车戏看得手心出汗", "节奏一点不拖", "反派压迫感够强", "长镜头打得很爽"],
             ["文戏太多", "剪辑碎得眼花", "反派动机站不住", "结尾收得仓促"]),
    "喜剧": (["笑点密而不尬", "全场一起笑出声", "演员状态特别松弛", "包袱抖得干净", "适合下班放松"],
             ["后半段强行煽情", "段子有点旧", "配角只会咋咋呼呼", "笑点集中在预告里"]),
    "剧情": (["人物弧光完整", "台词写得克制", "表演撑住了特写", "叙事不炫技但稳", "结尾留白很高级"],
             ["中段节奏拖", "支线收不回来", "情绪推得太满", "台词有点说教"]),
    "爱情": (["两个人的化学反应真", "台词不腻", "氛围感拉满", "结局没有强行圆满", "配角也很出彩"],
             ["误会桥段太老", "第三幕开始注水", "台词像念诗", "配角工具人"]),
    "悬疑": (["反转接得住", "伏笔埋得细", "推理链条完整", "结尾二刷才看懂", "氛围压得人不敢喘"],
             ["反转为了反而反", "线索给得太刻意", "结尾解释过多", "中段有点闷"]),
    "犯罪": (["案件尺度够狠", "表演全员在线", "氛围压抑得刚好", "收尾干净", "细节经得起推敲"],
             ["逻辑漏洞明显", "反派太脸谱化", "节奏忽快忽慢", "最后十分钟崩了"]),
    "恐怖": (["音效吓得人一激灵", "氛围营造到位", "惊吓点不靠 jump scare", "结尾细思极恐", "美术很邪"],
             ["吓人全靠突然响", "剧情经不起想", "中段开始重复", "结尾解释多余"]),
    "动画": (["画面每一帧都能当壁纸", "配音贴脸", "想象力飞出去了", "孩子看得很投入", "彩蛋藏得用心"],
             ["中段有点低幼", "配角功能化", "歌太多", "结尾收得急"]),
    "战争": (["战争场面够硬", "历史细节考究", "群像立得住", "情绪压得人喘不过气", "没有刻意煽情"],
             ["文戏略散", "支线太多", "说教味重", "结尾拖"]),
    "冒险": (["场景一个比一个壮", "节奏张弛有度", "主角魅力够", "世界观铺得开", "视效值票价"],
             ["中段跑图感重", "配角没记忆点", "结尾仓促", "设定解释太多"]),
    "奇幻": (["世界观自洽", "美术风格统一", "特效不廉价", "设定有巧思", "结尾留了钩子"],
             ["设定堆得太满", "中段讲设定", "反派太弱", "感情线突兀"]),
    "武侠": (["打戏有江湖气", "服化道讲究", "台词有古意", "动作设计干净", "配角个个有戏"],
             ["慢镜头太多", "剧情老套", "台词端着", "结尾仓促"]),
    "家庭": (["温情但不腻", "演员演得真", "细节全是生活", "适合全家看", "结尾克制"],
             ["煽情过猛", "矛盾解决太容易", "孩子台词成人化", "中段平淡"]),
    "其他": (["节奏舒服", "表演在线", "故事讲得完整", "镜头有想法", "配乐加分"],
             ["中段拖", "结尾仓促", "台词一般", "人物动机弱"]),
}

GOOD_TEMPLATES = [
    "《{title}》{aspect}比预期好，{good}。",
    "冲着{cast}来的，{good}，{aspect}没让人失望。",
    "本来没抱期待，结果{good}，值回票价。",
    "周末看的，{good}，全场反应都不错。",
    "{aspect}在线，{good}，就是{complaint}。",
    "二刷了，{good}，{aspect}依然能打。",
    "看完出来还在想{good}，{aspect}确实花了心思。",
    "被朋友安利来的，{good}，没吹。",
    "影院里有人鼓掌，{good}。",
    "同档期里最能打的，{good}。",
    "{cast}这次演得好，{good}。",
    "节奏舒服，{good}，两个小时不觉得长。",
    "带爸妈看的，{good}，他们比我还投入。",
    "细节经得起看，{good}。",
    "结尾收得漂亮，{good}。",
    "排片不多但值得跑一趟，{good}。",
    "大银幕看和在家看完全两回事，{good}。",
]

MID_TEMPLATES = [
    "优缺点都明显，{aspect}可以，但{complaint}。",
    "及格线以上，{good}，也就那样。",
    "看个热闹还行，{complaint}。",
    "前半段不错，{complaint}，后面泄了。",
    "{cast}撑着，{complaint}。",
    "期待值别拉太高，{good}，{complaint}。",
    "流水线水平，{complaint}。",
    "适合打发时间，{complaint}。",
    "优缺点五五开，{good}，{complaint}。",
]

BAD_TEMPLATES = [
    "{aspect}太满，{complaint}，坐不住。",
    "预告片即全部高光，{complaint}。",
    "演员没问题，{complaint}，剧本背锅。",
    "中途看了三次表，{complaint}。",
    "票价不值，{complaint}。",
    "冲着{cast}来的，结果{complaint}。",
    "逻辑硬伤太多，{complaint}。",
    "如坐针毡，{complaint}。",
    "朋友推荐来的，看完怀疑他品味，{complaint}。",
]

ASPECTS = ["剧情", "节奏", "表演", "配乐", "镜头", "结尾", "整体完成度", "氛围"]


def db_config():
    """从 application.yml 读连接信息，避免脚本里写死密码"""
    path = os.path.join(ROOT, "backend", "src", "main", "resources", "application.yml")
    user, pwd, name = "root", "", "movie_db"
    try:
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
    except Exception as exc:
        print("[warn] 读取 application.yml 失败：%s" % exc)
    return user, pwd, name


def genre_key(genre):
    if not genre:
        return "其他"
    first = genre.split(",")[0].strip()
    aliases = {"武侠": "武侠", "古装": "武侠", "历史": "战争", "家庭": "家庭"}
    if first in GENRE_DETAIL:
        return first
    return aliases.get(first, "其他")


def pick_cast(cast):
    if not cast:
        return "主演"
    name = cast.split(",")[0].split("/")[0].strip()
    return name or "主演"


def rating_bucket(base_rating, rnd):
    """根据影片评分决定好评/中评/差评的概率"""
    score = base_rating if base_rating else 7.0
    if score >= 8.0:
        good, mid = 0.78, 0.15
    elif score >= 7.0:
        good, mid = 0.62, 0.24
    elif score >= 6.0:
        good, mid = 0.45, 0.28
    else:
        good, mid = 0.28, 0.30
    r = rnd.random()
    if r < good:
        return "good"
    if r < good + mid:
        return "mid"
    return "bad"


def stars(kind, rnd):
    if kind == "good":
        return rnd.choices([5, 4], weights=[55, 45])[0]
    if kind == "mid":
        return rnd.choices([3, 4], weights=[80, 20])[0]
    return rnd.choices([2, 1], weights=[72, 28])[0]


def make_content(movie, kind, rnd):
    key = genre_key(movie["genre"])
    good_pool, bad_pool = GENRE_DETAIL[key]
    templates = GOOD_TEMPLATES if kind == "good" else MID_TEMPLATES if kind == "mid" else BAD_TEMPLATES
    template = rnd.choice(templates)
    text = template.format(
        title=movie["title"],
        cast=pick_cast(movie["cast"]),
        aspect=rnd.choice(ASPECTS),
        good=rnd.choice(good_pool),
        complaint=rnd.choice(bad_pool),
    )
    # 模板里没有占位符时再加一句细节，避免太短
    if len(text) < 12:
        text += rnd.choice(good_pool) + "。"
    return text.replace("''", "")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    user, pwd, name = db_config()
    conn = pymysql.connect(host="127.0.0.1", user=user, password=pwd, database=name,
                           charset="utf8mb4", autocommit=False)
    cur = conn.cursor(pymysql.cursors.DictCursor)

    cur.execute("SELECT id, title, genre, cast, run_end FROM movies")
    movies = cur.fetchall()
    cur.execute("SELECT id FROM users WHERE role <> 'admin'")
    users = [row["id"] for row in cur.fetchall()]
    cur.execute("SELECT user_id, movie_id FROM reviews")
    existing = {(row["user_id"], row["movie_id"]) for row in cur.fetchall()}
    print("影片 %d 部，用户 %d 个，已有评论 %d 条" % (len(movies), len(users), len(existing)))

    if not movies or not users:
        print("缺少影片或用户数据，退出")
        return

    today = datetime.now()
    rows = []
    rnd = random.Random(20261119)
    for movie in movies:
        target = 20 + (movie["id"] * 7) % 12  # 20–31 条
        made = 0
        guard = 0
        while made < target and guard < target * 8:
            guard += 1
            uid = rnd.choice(users)
            if (uid, movie["id"]) in existing:
                continue
            kind = rating_bucket(6.0 + (movie["id"] * 13 % 30) / 10.0, rnd)
            content = make_content(movie, kind, rnd)
            # 上映中的片子集中在近 90 天，其余分散在过去两年
            if movie.get("run_end") and movie["run_end"] >= today.date():
                days_ago = rnd.randint(0, 90)
            else:
                days_ago = rnd.randint(90, 730)
            created = today - timedelta(days=days_ago, minutes=rnd.randint(0, 1439))
            rows.append((uid, movie["id"], stars(kind, rnd), content, created))
            existing.add((uid, movie["id"]))
            made += 1

    print("计划新增 %d 条评论，覆盖 %d 部影片" % (len(rows), len({r[1] for r in rows})))
    if args.dry_run:
        for r in rows[:5]:
            print("  样例:", r[3], r[2], "星")
        return

    sql = "INSERT INTO reviews (user_id, movie_id, rating, content, create_time) VALUES (%s, %s, %s, %s, %s)"
    for i in range(0, len(rows), 500):
        cur.executemany(sql, rows[i:i + 500])
        conn.commit()
        print("  已写入 %d / %d" % (min(i + 500, len(rows)), len(rows)))

    cur.execute("SELECT COUNT(*) c FROM reviews")
    print("评论总数：%d" % cur.fetchone()["c"])
    cur.execute("SELECT COUNT(DISTINCT movie_id) c FROM reviews")
    print("覆盖影片：%d 部" % cur.fetchone()["c"])
    cur.execute("SELECT AVG(rating) a FROM reviews")
    print("平均评分：%.2f" % cur.fetchone()["a"])
    conn.close()


if __name__ == "__main__":
    sys.exit(main())
