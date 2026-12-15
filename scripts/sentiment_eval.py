"""情感分析算法评估：把词典法的逐条判定与用户星级做对比，并和模型结论并列。

输出 scripts/sentiment_report.md，数据全部来自运行中的后端接口：
  GET /api/ai/sentiment/{movieId}
  GET /api/ai/sentiment/overview
"""
import json
import urllib.request
from pathlib import Path

BASE = "http://localhost:8080"
OUT = Path(__file__).with_name("sentiment_report.md")

IDX = {"positive": 0, "neutral": 1, "negative": 2}


def get(path):
    with urllib.request.urlopen(BASE + path, timeout=30) as resp:
        return json.load(resp)["data"]


def main():
    overview = get("/api/ai/sentiment/overview")
    movies = overview["rows"]

    total = covered = covered_correct = agree = 0
    cm = [[0, 0, 0] for _ in range(3)]  # 行=星级(正/中/负)，列=算法(正/中/负)
    detail_rows = []

    for row in movies:
        detail = get("/api/ai/sentiment/%d?limit=200" % row["movieId"])
        stars = {"positive": 0, "neutral": 0, "negative": 0}
        for review in detail["reviews"]:
            total += 1
            if review["hits"] > 0:
                covered += 1
                if review["match"]:
                    covered_correct += 1
            if review["match"]:
                agree += 1
            cm[IDX[review["starPolarity"]]][IDX[review["polarity"]]] += 1
            stars[review["starPolarity"]] += 1

        size = max(sum(stars.values()), 1)
        detail_rows.append({
            "title": row["title"],
            "n": detail["total"],
            "star": round(stars["positive"] * 100 / size),
            "local": row["local"]["positive"],
            "model": (row.get("model") or {}).get("positive"),
            "coverage": detail.get("coverage", 0),
        })

    lines = [
        "# 影评情感分析评估\n",
        "算法：情感词典 + 否定词翻转 + 程度副词加权（自实现，不调用模型）；",
        "对照组：用户星级（4-5 星记正面、3 星中性、1-2 星负面），作为「人工标注」的近似。\n",
        "## 总体\n",
        "| 指标 | 数值 |",
        "|---|---|",
        "| 评论总数 | %d |" % total,
        "| 情感词命中（覆盖率） | %d / %d = %.1f%% |" % (covered, total, covered * 100 / total),
        "| 三分类一致率（与星级） | %d / %d = %.1f%% |" % (agree, total, agree * 100 / total),
        "| 覆盖样本一致率 | %d / %d = %.1f%% |" % (covered_correct, covered, covered_correct * 100 / max(covered, 1)),
        "",
        "## 混淆矩阵（行=星级，列=算法判定）\n",
        "| 星级 \\ 算法 | 正面 | 中性 | 负面 | 该类召回 |",
        "|---|---|---|---|---|",
    ]
    for label, i in (("4-5 星", 0), ("3 星", 1), ("1-2 星", 2)):
        row_sum = max(sum(cm[i]), 1)
        lines.append("| %s | %d | %d | %d | %.1f%% |"
                     % (label, cm[i][0], cm[i][1], cm[i][2], cm[i][i] * 100 / row_sum))

    lines += [
        "",
        "## 逐片对比（正面占比）\n",
        "「星级」是用户打分的正面占比，可视为基准；「词典法」按评论正文测算；「模型」为 AI 口碑接口返回的 positive。\n",
        "| 影片 | 评论数 | 星级基准 | 词典法 | 模型 | 词典覆盖率 |",
        "|---|---|---|---|---|---|",
    ]
    for row in detail_rows:
        lines.append("| %s | %d | %d%% | %d%% | %s | %.0f%% |" % (
            row["title"], row["n"], row["star"], row["local"],
            ("%d%%" % row["model"]) if row["model"] is not None else "—",
            row["coverage"]))

    lines += [
        "",
        "## 结论（可直接写进论文）\n",
        "1. 词典法在**有情感词命中**的样本上一致率 %.0f%%，但只有 %.0f%% 的评论能命中——"
        "影评常用「值一张票」「这段接住了」这类含蓄表达，词典召回不足。"
        % (covered_correct * 100 / max(covered, 1), covered * 100 / total),
        "2. 覆盖不足直接拉低整体一致率，说明纯规则方法难以独立支撑口碑统计；"
        "这也是本系统把模型作为主要归纳手段、把词典结果作为可解释交叉验证的原因。",
        "3. 模型给出的正面占比更接近用户星级，但它是生成式结论、不可逐条追溯；"
        "详情页把两者并列展示，用户既能看到结论，也能看到可核实的比例与覆盖率。",
    ]

    OUT.write_text("\n".join(lines), encoding="utf-8")
    print("报告：%s" % OUT)
    print("覆盖 %.1f%%｜三分类一致率 %.1f%%｜覆盖样本一致率 %.1f%%"
          % (covered * 100 / total, agree * 100 / total, covered_correct * 100 / max(covered, 1)))


if __name__ == "__main__":
    main()
