# -*- coding: utf-8 -*-
"""生成推荐系统架构图：热路径（本地算法）与离线 AI 的边界。"""
import os
from PIL import Image, ImageDraw, ImageFont

W, H = 1600, 980
BG = (255, 255, 255)
INK = (31, 41, 55)
MUTED = (107, 114, 128)
RED = (229, 9, 20)
RED_BG = (255, 241, 242)
BLUE = (37, 99, 235)
BLUE_BG = (239, 246, 255)
GRAY_BG = (249, 250, 251)
BORDER = (209, 213, 219)

FONT = r"C:\Windows\Fonts\msyh.ttc"


def font(size, bold=False):
    return ImageFont.truetype(FONT, size)


F_TITLE = font(38, True)
F_BOX = font(23, True)
F_TEXT = font(18)
F_SMALL = font(16)
F_NOTE = font(17)


def rounded(draw, xy, radius=16, fill=GRAY_BG, outline=BORDER, width=2, dashed=False):
    x1, y1, x2, y2 = xy
    if not dashed:
        draw.rounded_rectangle(xy, radius=radius, fill=fill, outline=outline, width=width)
        return
    # 手绘虚线圆角矩形：四条边分段
    step, gap = 14, 8
    for x in range(x1 + radius, x2 - radius, step + gap):
        draw.line([(x, y1), (min(x + step, x2 - radius), y1)], fill=outline, width=width)
        draw.line([(x, y2), (min(x + step, x2 - radius), y2)], fill=outline, width=width)
    for y in range(y1 + radius, y2 - radius, step + gap):
        draw.line([(x1, y), (x1, min(y + step, y2 - radius))], fill=outline, width=width)
        draw.line([(x2, y), (x2, min(y + step, y2 - radius))], fill=outline, width=width)
    draw.arc([x1, y1, x1 + 2 * radius, y1 + 2 * radius], 180, 270, fill=outline, width=width)
    draw.arc([x2 - 2 * radius, y1, x2, y1 + 2 * radius], 270, 360, fill=outline, width=width)
    draw.arc([x1, y2 - 2 * radius, x1 + 2 * radius, y2], 90, 180, fill=outline, width=width)
    draw.arc([x2 - 2 * radius, y2 - 2 * radius, x2, y2], 0, 90, fill=outline, width=width)


def arrow(draw, start, end, color=INK, width=3, dashed=False, label=None, label_offset=(0, -26)):
    x1, y1 = start
    x2, y2 = end
    if dashed:
        total = max(abs(x2 - x1), abs(y2 - y1))
        step, gap = 12, 8
        for d in range(0, total, step + gap):
            t1 = d / total
            t2 = min((d + step) / total, 1)
            draw.line([(x1 + (x2 - x1) * t1, y1 + (y2 - y1) * t1),
                       (x1 + (x2 - x1) * t2, y1 + (y2 - y1) * t2)], fill=color, width=width)
    else:
        draw.line([start, end], fill=color, width=width)
    # 箭头
    if abs(x2 - x1) >= abs(y2 - y1):
        direction = 1 if x2 > x1 else -1
        points = [(x2, y2), (x2 - direction * 16, y2 - 8), (x2 - direction * 16, y2 + 8)]
    else:
        direction = 1 if y2 > y1 else -1
        points = [(x2, y2), (x2 - 8, y2 - direction * 16), (x2 + 8, y2 - direction * 16)]
    draw.polygon(points, fill=color)
    if label:
        draw.text((min(x1, x2) + label_offset[0], min(y1, y2) + label_offset[1]),
                  label, font=F_SMALL, fill=MUTED)


def text_block(draw, x, y, title, lines, color=INK, line_gap=27):
    draw.text((x, y), title, font=F_BOX, fill=color)
    yy = y + 38
    for line in lines:
        draw.text((x, yy), line, font=F_TEXT, fill=MUTED if color == INK else color)
        yy += line_gap
    return yy


def main():
    img = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(img)

    d.text((60, 40), "推荐系统架构：首页热路径不调用大模型", font=F_TITLE, fill=INK)
    d.text((60, 92), "推荐 = 本地打分（毫秒级）；大模型只做离线特征，结果落库后由本地算法读取",
           font=F_TEXT, fill=MUTED)

    # 热路径四个盒子
    y1, y2 = 170, 340
    boxes = [
        ((60, y1, 330, y2), "① 首页", ["GET /api/recommendations", "limit=8 · genres=…"]),
        ((370, y1, 680, y2), "② RecommendService", ["上下文缓存 60s", "候选过滤 / 结果缓存 3min"]),
        ((720, y1, 1050, y2), "③ RecommendScorer", ["5 路信号加权", "多样性重排 → Top-8"]),
        ((1090, y1, 1540, y2), "④ 返回 JSON", ["片名 / 匹配度 / 理由", "8ms · 0 token"]),
    ]
    for (xy, title, lines) in boxes:
        rounded(d, xy, fill=RED_BG, outline=RED)
        text_block(d, xy[0] + 22, xy[1] + 20, title, lines)

    arrow(d, (335, 255), (362, 255), RED)
    arrow(d, (685, 255), (712, 255), RED)
    arrow(d, (1055, 255), (1082, 255), RED)
    d.text((60, 665), "热路径：2 条 SQL / 60 秒 + 内存打分，①→④ 全程无任何外部调用",
           font=F_SMALL, fill=MUTED)

    # 下方：数据源
    db = (60, 450, 330, 620)
    rounded(d, db, fill=GRAY_BG)
    text_block(d, 82, 470, "MySQL 行为库", ["movies（211 部）", "watch_history（4008 条）", "favorites（560 条）"])

    mem = (370, 450, 800, 650)
    rounded(d, mem, fill=GRAY_BG)
    text_block(d, 392, 470, "内存行为矩阵（60 秒重建）",
               ["用户 × 影片权重：(r-3)·exp(-Δdays/180)", "物品相似度：15,795 个非零对", "用户相似度：Top-20 邻居", "热度 / 新鲜度归一"])

    arrow(d, (335, 535), (362, 535), INK)
    arrow(d, (575, 445), (575, 350), INK)
    d.text((590, 400), "命中直接返回", font=F_SMALL, fill=MUTED)

    # 离线 AI 区（虚线）
    offline = (900, 470, 1540, 820)
    rounded(d, offline, fill=BLUE_BG, outline=BLUE, dashed=True)
    d.text((928, 492), "离线批处理（每日 / 每周，不在请求链路）", font=F_BOX, fill=BLUE)
    d.text((928, 536), "DeepSeek 批量生成，失败自动退回类型标签", font=F_TEXT, fill=MUTED)
    d.text((928, 582), "• 电影语义标签：211 部 / 每批 10 部 ≈ 22 次", font=F_TEXT, fill=INK)
    d.text((928, 616), "• 用户口味摘要：123 人 / 周 ≈ 123 次", font=F_TEXT, fill=INK)
    d.text((928, 650), "• 结果写回 movies.ai_tags / user_taste_profile", font=F_TEXT, fill=INK)
    d.text((928, 706), "请求时只读数据库 / 内存，不调用模型", font=F_TEXT, fill=BLUE)
    d.text((928, 744), "成本对比：每次调模型 1000+ 次/天、+2~4 秒", font=F_SMALL, fill=MUTED)
    d.text((928, 772), "离线方案：22 次一次性 + 123 次/周、0 毫秒", font=F_SMALL, fill=MUTED)

    # 离线 → 内存（虚线，表示下次请求读取）
    arrow(d, (900, 640), (805, 640), BLUE, dashed=True, label="只读", label_offset=(-30, -30))

    # 底部结论条
    rounded(d, (60, 720, 900, 890), fill=(254, 252, 232), outline=(234, 179, 8))
    d.text((82, 742), "为什么不把大模型放进首页", font=F_BOX, fill=(146, 64, 14))
    d.text((82, 784), "2~4 秒延迟、按次计费、结果不可复现、用户历史每次外发；", font=F_TEXT, fill=(120, 53, 15))
    d.text((82, 820), "推荐是排序问题：CF + 内容 + 热度更稳、可解释、可离线评估。", font=F_TEXT, fill=(120, 53, 15))

    out = r"C:\Users\树叶\Desktop\论文材料\插图\图_推荐系统架构.png"
    os.makedirs(os.path.dirname(out), exist_ok=True)
    img.save(out, "PNG")
    print("saved", out, img.size)


if __name__ == "__main__":
    main()
