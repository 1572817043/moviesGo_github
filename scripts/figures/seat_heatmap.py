"""座位评分热力图：直接读 /api/ai/agent/seatmap 的分数，画成可放进论文的图。

用法：python scripts/figures/seat_heatmap.py [screeningId]
"""
import json
import sys
import urllib.request
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

API = "http://localhost:8080/api/ai/agent/seatmap/{}?count=2&zone=middle"
OUT = Path.home() / "Desktop" / "论文材料" / "插图" / "图_座位评分热力图.png"
FONT = "C:/Windows/Fonts/msyh.ttc"

CELL = 74
PAD_L, PAD_T, PAD_R, PAD_B = 96, 168, 46, 96


def color(score, low=20.0, high=100.0):
    """低分偏冷（灰蓝）→ 高分偏暖（红）"""
    t = max(0.0, min(1.0, (score - low) / max(high - low, 1e-6)))
    # 蓝灰 (70,86,110) → 红 (229,9,20)
    r = int(70 + (229 - 70) * t)
    g = int(86 + (9 - 86) * t)
    b = int(110 + (20 - 110) * t)
    return r, g, b


def main():
    sid = int(sys.argv[1]) if len(sys.argv) > 1 else 1297
    with urllib.request.urlopen(API.format(sid), timeout=20) as resp:
        data = json.load(resp)["data"]

    rows, cols = data["rows"], data["cols"]
    seats = {(s["row"], s["col"]): s for s in data["seats"]}
    rec = set(data.get("recommended") or [])

    width = PAD_L + cols * CELL + PAD_R
    height = PAD_T + rows * CELL + PAD_B
    img = Image.new("RGB", (width, height), "#ffffff")
    draw = ImageDraw.Draw(img)

    font = ImageFont.truetype(FONT, 22)
    small = ImageFont.truetype(FONT, 17)
    title_font = ImageFont.truetype(FONT, 30)
    tiny = ImageFont.truetype(FONT, 15)

    draw.text((PAD_L, 26), "影厅座位评分热力图", font=title_font, fill="#1a1a1a")
    draw.text((PAD_L, 68),
              "场次 #%d · %s · 评分 = 位置 0.50 + 视角 0.35 + 邻座舒适 0.15"
              % (sid, data.get("hall")),
              font=small, fill="#666666")

    # 银幕
    screen_y = PAD_T - 44
    draw.rounded_rectangle([PAD_L + 20, screen_y, PAD_L + cols * CELL - 20, screen_y + 9],
                           radius=5, fill="#b9bec9")
    sw = draw.textlength("银幕", font=tiny)
    draw.text((PAD_L + (cols * CELL - sw) / 2, screen_y + 16), "银幕", font=tiny, fill="#8a8f9c")

    # 颜色映射按实际分值区间拉伸，避免所有座位都挤在深红
    free_scores = [s.get("score", 0) for s in seats.values() if s["status"] == "free"]
    low = min(free_scores) if free_scores else 0
    high = max(free_scores) if free_scores else 100

    for r in range(1, rows + 1):
        draw.text((PAD_L - 52, PAD_T + (r - 1) * CELL + CELL // 2 - 12),
                  "%d排" % r, font=small, fill="#555555")
        for c in range(1, cols + 1):
            seat = seats[(r, c)]
            x = PAD_L + (c - 1) * CELL
            y = PAD_T + (r - 1) * CELL
            box = [x + 5, y + 5, x + CELL - 5, y + CELL - 5]
            if seat["status"] == "free":
                fill = color(seat.get("score", 0), low, high)
                draw.rounded_rectangle(box, radius=10, fill=fill)
                label = "%.0f" % seat.get("score", 0)
                tw = draw.textlength(label, font=small)
                draw.text((x + (CELL - tw) / 2, y + 14), label, font=small, fill="#ffffff")
                if seat["label"] in rec:
                    draw.rounded_rectangle(box, radius=10, outline="#111111", width=4)
                    draw.text((x + (CELL - 18) / 2, y + 40), "推荐", font=tiny, fill="#ffffff")
            else:
                draw.rounded_rectangle(box, radius=10, fill="#e6e8ee")
                label = "锁" if seat["status"] == "locked" else "售"
                tw = draw.textlength(label, font=small)
                draw.text((x + (CELL - tw) / 2, y + CELL // 2 - 12), label,
                          font=small, fill="#9aa0ad")

    # 图例：色带
    bar_w, bar_h = 240, 16
    bx, by = PAD_L, PAD_T + rows * CELL + 34
    for i in range(bar_w):
        score = low + (high - low) * i / bar_w
        draw.line([(bx + i, by), (bx + i, by + bar_h)], fill=color(score, low, high))
    draw.rectangle([bx, by, bx + bar_w, by + bar_h], outline="#cccccc")
    draw.text((bx, by + bar_h + 8), "%.0f 分" % low, font=tiny, fill="#777777")
    draw.text((bx + bar_w - 34, by + bar_h + 8), "%.0f 分" % high, font=tiny, fill="#777777")
    draw.text((bx + bar_w + 26, by - 2),
              "灰底为不可售；黑框为算法推荐（同排连座得分最高）", font=tiny, fill="#777777")

    OUT.parent.mkdir(parents=True, exist_ok=True)
    img.save(OUT, dpi=(240, 240))
    print("saved", OUT, img.size)


if __name__ == "__main__":
    main()
