# -*- coding: utf-8 -*-
"""
重绘生成海报（v2）：类型色渐变 + 噪点 + 垂直类型水印 + 标题排版 + 导演/主演 + 底栏。
只处理 movies.poster_path like 'gen_%' 的影片，按原文件名覆盖。
"""
import os, math, colorsys
import numpy as np
import pymysql
from PIL import Image, ImageDraw, ImageFont, ImageFilter

DB = dict(host="localhost", user="root", password="a1572817043", database="movie_db", charset="utf8mb4")
UPLOAD = r"C:\Users\树叶\Downloads\-movies_project-main\-movies_project-main\backend\movie_uploads"
FB = r"C:\Windows\Fonts\msyhbd.ttc"
FR = r"C:\Windows\Fonts\msyh.ttc"
W, H = 300, 420

GENRE_HUE = {  # 基础色相（度）、饱和度、亮度
    "科幻": (212, 0.62, 0.34), "动作": (6, 0.72, 0.32), "喜剧": (38, 0.70, 0.38),
    "剧情": (210, 0.16, 0.30), "爱情": (338, 0.55, 0.36), "悬疑": (186, 0.34, 0.24),
    "恐怖": (0, 0.55, 0.16), "动画": (198, 0.60, 0.36), "奇幻": (268, 0.50, 0.32),
    "犯罪": (34, 0.28, 0.22), "战争": (48, 0.26, 0.26), "历史": (36, 0.42, 0.26),
    "武侠": (150, 0.28, 0.24), "纪录片": (160, 0.20, 0.24), "音乐": (292, 0.48, 0.30),
}

TAGLINES = {
    "科幻": ["在星海尽头，人类仍在寻找答案", "当技术越过边界，人还剩下什么", "时间不是线，是一个圈"],
    "动作": ["一次选择，换来整座城的追捕", "退无可退时，只剩向前", "拳头落地之前，没人认输"],
    "喜剧": ["生活很苦，但笑话是免费的", "笑到最后一秒，才明白其中辛酸", "成年人的崩溃，从一场误会开始"],
    "剧情": ["有些告别，要用一生来完成", "平凡的人，也有不肯低头的时刻", "时间会替所有人保守秘密"],
    "爱情": ["喜欢是放肆，爱是克制", "我们错过的，不只是那几年", "在所有告别里，我最喜欢明天见"],
    "悬疑": ["每个人都在说谎，包括死者", "真相只有一层，谎言有很多层", "你看到的，是有人想让你看到的"],
    "恐怖": ["有些门，打开就不该关上", "它记得你做过的一切", "别回头，它就在你身后"],
    "动画": ["长大以后，别忘了那个夏天的梦", "世界很大，值得你勇敢一次", "每个孩子都曾是自己的英雄"],
    "奇幻": ["命运选中的人，往往最后一个知道", "旧世界的尽头，是新的传说", "有些力量，要用代价来换"],
    "犯罪": ["没有完美的罪案，只有还没找到的破绽", "规则之外，还有代价", "每一笔账，迟早都要还"],
    "战争": ["活下来的人，替所有人记得", "在炮火之间，人性最后一次闪光", "有些阵地，必须有人守住"],
    "历史": ["一个决定，改写一个时代", "历史从不温柔，它只记录结果", "被遗忘的名字，也曾改变潮水的方向"],
    "武侠": ["江湖不是打打杀杀，是人情世故", "剑出鞘那刻，恩怨就已注定", "侠字拆开，是一个人扛着两个人"],
    "纪录片": ["真实，比故事更锋利", "把镜头对准生活本身", "时间会留下它想留下的"],
    "音乐": ["有些话说不出口，就唱出来", "一颗音符落下，整个世界安静", "声音停了，情绪还在"],
}


def font(path, size):
    return ImageFont.truetype(path, size)


def wrap(text, f, maxw):
    lines, cur = [], ""
    for ch in text:
        if f.getlength(cur + ch) <= maxw:
            cur += ch
        else:
            lines.append(cur); cur = ch
    if cur:
        lines.append(cur)
    return lines


def hsv(h, s, v):
    r, g, b = colorsys.hsv_to_rgb(h / 360.0, s, v)
    return int(r * 255), int(g * 255), int(b * 255)


def make(movie):
    title, genres, director, cast, year, path = movie
    main = genres.split(",")[0] if genres else "剧情"
    base_h, sat, val = GENRE_HUE.get(main, (210, 0.2, 0.28))
    # 同名不同片做轻微色相抖动，避免同类型完全撞色
    jitter = (sum(map(ord, title)) % 17) - 8
    h1 = (base_h + jitter) % 360
    c1 = hsv(h1, sat, max(0.10, val * 0.55))
    c2 = hsv((h1 + 18) % 360, min(1, sat * 1.05), min(0.62, val * 1.35))
    c3 = hsv((h1 - 22) % 360, sat * 0.7, 0.08)

    # 对角渐变（左上深 → 右下亮 → 底部压暗）
    yy, xx = np.mgrid[0:H, 0:W]
    t = (xx / W * 0.55 + yy / H * 0.45)
    img = np.zeros((H, W, 3), dtype=np.float32)
    for i in range(3):
        img[..., i] = c1[i] + (c2[i] - c1[i]) * t
    # 底部压暗，给底栏留空间
    shade = np.clip((yy / H - 0.62) / 0.38, 0, 1)[..., None] ** 1.4
    img = img * (1 - 0.55 * shade) + np.array(c3, dtype=np.float32) * (0.55 * shade)

    # 中心聚光
    cx, cy = W * 0.5, H * 0.46
    dist = np.sqrt((xx - cx) ** 2 + (yy - cy) ** 2) / math.hypot(W, H)
    img *= (1.18 - 0.55 * dist)[..., None]
    img = np.clip(img, 0, 255).astype(np.uint8)

    im = Image.fromarray(img, "RGB")
    d = ImageDraw.Draw(im, "RGBA")

    # 垂直类型水印（右侧一列大字，低透明度）
    wm_f = font(FB, 150)
    wm = main[0] if len(main) == 2 else main
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    ld.text((W - 108, H * 0.10), wm, font=wm_f, fill=(255, 255, 255, 26))
    im.paste(layer, (0, 0), layer)

    # 噪点
    noise = Image.effect_noise((W, H), 22).convert("L").point(lambda v: int(abs(v - 128) * 0.42))
    im = Image.composite(Image.new("RGB", (W, H), (255, 255, 255)), im, noise.point(lambda v: v // 6))
    im = im.filter(ImageFilter.GaussianBlur(0.3))
    d = ImageDraw.Draw(im, "RGBA")

    # 类型标签
    f_tag = font(FB, 14)
    tw = f_tag.getlength(main)
    d.rounded_rectangle([16, 16, 16 + tw + 20, 42], radius=3, fill=(0, 0, 0, 150), outline=(255, 255, 255, 40))
    d.text((26, 21), main, font=f_tag, fill=(255, 255, 255, 240))

    # 年份（右上）
    f_yr = font(FR, 13)
    d.text((W - 16 - f_yr.getlength(str(year)), 22), str(year), font=f_yr, fill=(255, 255, 255, 170))

    # 标题
    f_t = font(FB, 31 if len(title) <= 6 else (27 if len(title) <= 11 else 24))
    lines = wrap(title, f_t, W - 44)[:3]
    ty = 96
    for ln in lines:
        d.text((20, ty + 1), ln, font=f_t, fill=(0, 0, 0, 120))  # 阴影
        d.text((20, ty), ln, font=f_t, fill=(255, 255, 255, 255))
        ty += int(f_t.size * 1.22)

    # 分隔线
    d.line([(20, ty + 14), (W - 20, ty + 14)], fill=(255, 255, 255, 90), width=1)

    # 导演 / 主演
    f_m = font(FR, 13)
    d.text((20, ty + 26), f"导演  {director}", font=f_m, fill=(255, 255, 255, 205))
    cast_names = " / ".join([c.strip() for c in (cast or "").split(",")][:3])
    if main == "纪录片":
        cast_names = ""
    if cast_names:
        for i, ln in enumerate(wrap("主演  " + cast_names, f_m, W - 40)[:2]):
            d.text((20, ty + 48 + i * 19), ln, font=f_m, fill=(255, 255, 255, 165))

    # 类型宣传语（填充中下部留白）
    tag = TAGLINES.get(main, ["一部值得走进影院的电影"])
    tag = tag[sum(map(ord, title)) % len(tag)]
    f_tagline = font(FR, 15)
    tl_y = max(ty + 96, int(H * 0.58))
    for i, ln in enumerate(wrap("「" + tag + "」", f_tagline, W - 44)[:3]):
        d.text((20, tl_y + i * 24), ln, font=f_tagline, fill=(255, 255, 255, 140))

    # 底栏
    d.rectangle([0, H - 46, W, H], fill=(0, 0, 0, 205))
    f_b = font(FB, 13)
    d.text((20, H - 31), "MOVIEGO", font=f_b, fill=(255, 255, 255, 230))
    d.text((W - 20 - f_b.getlength("CINEMA"), H - 31), "CINEMA", font=f_b, fill=(255, 255, 255, 150))

    # 细边框
    d.rectangle([0, 0, W - 1, H - 1], outline=(255, 255, 255, 28), width=1)

    im.save(os.path.join(UPLOAD, path), quality=90)
    return path


def main():
    conn = pymysql.connect(**DB)
    cur = conn.cursor()
    cur.execute("SELECT title, genre, director, cast, YEAR(release_date), poster_path FROM movies WHERE poster_path LIKE 'gen_%'")
    rows = cur.fetchall()
    conn.close()
    for i, m in enumerate(rows, 1):
        make(m)
        if i % 40 == 0:
            print("done", i)
    print("total", len(rows))


if __name__ == "__main__":
    main()
