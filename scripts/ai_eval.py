#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
AI 助手评估脚本（论文「测试与分析」章节用）

做三件事：
1. 跑 30 条人工用例，统计工具调用命中率、关键词命中率、平均耗时与 token
2. 同样提问再走一次「无工具直连模型」，作为对照组
3. 用数据库里的真实排片与影片清单校验回答，统计编造影片名与编造场次时间的比例

用法：
    python scripts/ai_eval.py
输出：
    scripts/eval_report.md      人看的汇总
    scripts/eval_raw.json       原始结果，便于二次分析
"""

import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request
from datetime import date, timedelta

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BASE = os.environ.get("APP_BASE", "http://localhost:8080")
CASES_PATH = os.path.join(ROOT, "scripts", "eval_cases.json")
REPORT_PATH = os.path.join(ROOT, "scripts", "eval_report.md")
RAW_PATH = os.path.join(ROOT, "scripts", "eval_raw.json")

TIME_RE = re.compile(r"(\d{1,2})\s*[:：]\s*(\d{2})")
TITLE_RE = re.compile(r"《([^》]{1,30})》")


def db_config():
    """从 application.yml 读取数据源账号，避免脚本里硬编码密码"""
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


DB_USER, DB_PASS, DB_NAME = db_config()


def sql(query):
    cmd = ["mysql", "-u" + DB_USER, "-p" + DB_PASS, "-B", "-N",
           "--default-character-set=utf8mb4", DB_NAME, "-e", query]
    out = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="ignore")
    if out.returncode != 0:
        raise RuntimeError("SQL 失败：%s" % (out.stderr or "").strip()[:200])
    rows = []
    for line in out.stdout.strip().split("\n"):
        if line.strip():
            rows.append(line.split("\t"))
    return rows


def post_json(path, payload, timeout=180):
    req = urllib.request.Request(
        BASE + path,
        data=json.dumps(payload, ensure_ascii=False).encode("utf-8"),
        headers={"Content-Type": "application/json"},
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        body = json.loads(resp.read().decode("utf-8"))
    if body.get("code") != 200:
        raise RuntimeError(body.get("message") or ("接口返回 %s" % body.get("code")))
    return body.get("data") or {}


def load_truth():
    """真实排片：{片名: {日期: {时间}}}，另返回全部影片名。

    每次用例前重新读取，避免排片生成任务改库导致校验数据过期
    （曾出现把模型正确回答误判为编造的情况）。
    """
    rows = sql(
        "SELECT m.title, DATE_FORMAT(s.start_time, '%Y-%m-%d'), "
        "DATE_FORMAT(s.start_time, '%H:%i') "
        "FROM screenings s JOIN movies m ON m.id = s.movie_id"
    )
    truth = {}
    for title, day, hhmm in rows:
        truth.setdefault(title.strip(), {}).setdefault(day, set()).add(hhmm)
    titles = [r[0].strip() for r in sql("SELECT title FROM movies") if r and r[0].strip()]
    return truth, titles


def load_provider():
    rows = sql(
        "SELECT base_url, api_key, chat_model FROM ai_provider_config "
        "WHERE enabled = 1 ORDER BY is_default DESC, id LIMIT 1"
    )
    if not rows:
        raise RuntimeError("没有可用的模型配置")
    return rows[0][0].rstrip("/"), rows[0][1], rows[0][2]


def baseline_answer(provider, question):
    """对照组：不给工具、不给排片数据，让模型凭自己的知识回答"""
    base_url, api_key, model = provider
    if base_url.endswith("/anthropic"):
        base_url = base_url[: -len("/anthropic")]
    payload = {
        "model": model,
        "messages": [
            {"role": "system", "content": "你是影城的购票助手，请直接、简短地回答用户问题。"},
            {"role": "user", "content": question},
        ],
        "max_tokens": 300,
        "temperature": 0.7,
    }
    req = urllib.request.Request(
        base_url + "/chat/completions",
        data=json.dumps(payload, ensure_ascii=False).encode("utf-8"),
        headers={"Content-Type": "application/json", "Authorization": "Bearer " + api_key},
    )
    try:
        with urllib.request.urlopen(req, timeout=120) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        return data["choices"][0]["message"].get("content") or ""
    except Exception as exc:
        return "[调用失败] %s" % exc


def parse_dates(text):
    """从回答里抽出明确日期，统一成 YYYY-MM-DD；识别 11月19日 / 11-19 / 今天 / 明天 / 后天"""
    today = date.today()
    out = set()
    for m, d in re.findall(r"(\d{1,2})\s*月\s*(\d{1,2})\s*[日号]", text):
        try:
            out.add(date(today.year, int(m), int(d)).isoformat())
        except ValueError:
            pass
    for m, d in re.findall(r"(?<!\d)(\d{1,2})-(\d{1,2})(?!\d)", text):
        try:
            out.add(date(today.year, int(m), int(d)).isoformat())
        except ValueError:
            pass
    for kw, off in (("今天", 0), ("今日", 0), ("明天", 1), ("明日", 1), ("后天", 2)):
        if kw in text:
            out.add((today + timedelta(days=off)).isoformat())
    return out


def check_times(answer, truth):
    """校验回答里的场次时间。

    返回 (hard, soft)：
      hard —— 提到的影片在全部排片里都没有这个时间，属于凭空编造；
      soft —— 时间对该影片存在，但不在回答所述的那一天，属于日期错配。
    先按片名归属判定，片名缺失时退回全库判定，尽量不冤枉模型。
    """
    if not answer:
        return [], []
    times = {"%02d:%s" % (int(h), m) for h, m in TIME_RE.findall(answer)}
    if not times:
        return [], []
    mentioned = [t for t in truth if t in answer]
    days = parse_dates(answer)
    pools = [truth[t] for t in mentioned] if mentioned else list(truth.values())
    all_slots = set()
    same_day = set()
    for by_day in pools:
        for day, slots in by_day.items():
            all_slots |= slots
            if day in days:
                same_day |= slots
    hard = sorted(t for t in times if t not in all_slots)
    soft = sorted(t for t in times if t in all_slots and days and t not in same_day)
    return hard, soft


def invented_times(answer, truth):
    """回答里出现、但在真实排片里查不到的时间"""
    return check_times(answer, truth)[0]


DOC_HINTS = ("须知", "规则", "条款", "政策", "说明", "公约", "办法")
CLAUSE_RE = re.compile(r"第[一二三四五六七八九十\d]+条")


def fake_movies(answer, titles):
    """回答里用《》引用、但影片表里不存在的片名

    规则问答的回答会带《儿童票与入场须知·第四条》这类知识库文档出处，
    它不是影片，按关键字与「第 N 条」模式排除，避免误判为编造片名。
    """
    if not answer:
        return []
    fakes = []
    for name in TITLE_RE.findall(answer):
        norm = name.strip()
        if not norm:
            continue
        if any(h in norm for h in DOC_HINTS) or CLAUSE_RE.search(norm):
            continue
        if any(norm in t or t in norm for t in titles):
            continue
        if norm not in fakes:
            fakes.append(norm)
    return fakes


def verifiable(answer, truth):
    """是否给出了具体时间，且这些时间都能在排片表里查到"""
    if not answer:
        return False
    if not TIME_RE.search(answer):
        return False
    return not invented_times(answer, truth)


def run_case(case, truth, titles, provider):
    started = time.time()
    row = {
        "id": case["id"], "cat": case["cat"], "q": case["q"],
        "tools_used": [], "tool_ok": False, "kw_ok": False,
        "answer": "", "latency_ms": 0, "tokens": 0,
        "invented": [], "datemiss": [], "fake": [], "verifiable": False,
        "draft_expected": bool(case.get("draft")), "draft_hit": False,
        "baseline": "", "baseline_invented": [], "baseline_datemiss": [],
        "baseline_fake": [], "baseline_verifiable": False, "error": "",
    }
    try:
        if case["cat"] == "规则":
            res = post_json("/api/ai/qa", {"question": case["q"]})
            row["answer"] = res.get("answer", "")
            row["tools_used"] = ["qa"] if res.get("refs") else []
            row["tokens"] = res.get("tokens") or 0
            row["latency_ms"] = res.get("latencyMs") or int((time.time() - started) * 1000)
            row["tool_ok"] = "qa" in row["tools_used"]
        else:
            res = post_json("/api/ai/agent/chat", {"message": case["q"]})
            row["answer"] = res.get("answer", "")
            row["tools_used"] = [s.get("tool") for s in (res.get("steps") or [])]
            row["tokens"] = res.get("tokens") or 0
            row["latency_ms"] = int((time.time() - started) * 1000)
            used = set(t for t in row["tools_used"] if t)
            # 命中口径：检索类工具是否都调用了；是否真的下单草稿单独统计
            row["tool_ok"] = (all(t in used for t in case.get("tools", []))
                              and (not case.get("tools_any") or any(t in used for t in case["tools_any"])))
            row["draft_hit"] = "draft_order" in used
    except Exception as exc:
        row["error"] = str(exc)

    row["kw_ok"] = all(k in row["answer"] for k in case.get("keywords", []))
    row["invented"], row["datemiss"] = check_times(row["answer"], truth)
    row["fake"] = fake_movies(row["answer"], titles)
    row["verifiable"] = verifiable(row["answer"], truth)

    row["baseline"] = baseline_answer(provider, case["q"])
    row["baseline_invented"], row["baseline_datemiss"] = check_times(row["baseline"], truth)
    row["baseline_fake"] = fake_movies(row["baseline"], titles)
    row["baseline_verifiable"] = verifiable(row["baseline"], truth)
    return row


def main():
    cases = json.load(open(CASES_PATH, encoding="utf-8"))["cases"]
    truth, titles = load_truth()
    provider = load_provider()
    print("已载入 %d 条用例、%d 部影片的排片数据" % (len(cases), len(truth)))

    rows = []
    for case in cases:
        truth, titles = load_truth()   # 每条用例前刷新，排片生成任务改库也不影响判定
        row = run_case(case, truth, titles, provider)
        rows.append(row)
        flag = "OK " if (row["tool_ok"] and not row["error"]) else "!! "
        print("%s %2d %-4s 工具%s 可核实%s 编造片名%d/%d  %s" % (
            flag, row["id"], row["cat"],
            "✓" if row["tool_ok"] else "×",
            "✓" if row["verifiable"] else "×",
            len(row["fake"]), len(row["baseline_fake"]),
            row["q"][:24]))

    write_report(rows)
    json.dump(rows, open(RAW_PATH, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    print("报告：%s" % REPORT_PATH)
    return 0


def recheck():
    """不再调用模型，只用已保存的原始结果重算派生指标并重写报告

    用于修正判定规则（如把知识库文档名排除出「编造片名」）后回溯历史数据。
    """
    rows = json.load(open(RAW_PATH, encoding="utf-8"))
    cases = {c["id"]: c for c in json.load(open(CASES_PATH, encoding="utf-8"))["cases"]}
    _, titles = load_truth()
    for r in rows:
        case = cases.get(r["id"], {})
        used = set(t for t in (r.get("tools_used") or []) if t)
        r["tool_ok"] = (all(t in used for t in case.get("tools", []))
                        and (not case.get("tools_any") or any(t in used for t in case["tools_any"])))
        r["draft_expected"] = bool(case.get("draft"))
        r["draft_hit"] = "draft_order" in used
        r["fake"] = fake_movies(r.get("answer") or "", titles)
        r["baseline_fake"] = fake_movies(r.get("baseline") or "", titles)
        r["kw_ok"] = all(k in (r.get("answer") or "") for k in case.get("keywords", []))
    json.dump(rows, open(RAW_PATH, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
    write_report(rows)
    print("已按当前判定规则重算，报告：%s" % REPORT_PATH)
    return 0


def write_report(rows):
    total = len(rows)
    tool_rate = sum(1 for r in rows if r["tool_ok"]) / total * 100
    kw_rate = sum(1 for r in rows if r["kw_ok"]) / total * 100
    agent_ok = sum(1 for r in rows if r["verifiable"])
    base_ok = sum(1 for r in rows if r["baseline_verifiable"])
    agent_fake = sum(len(r["fake"]) for r in rows)
    base_fake = sum(len(r["baseline_fake"]) for r in rows)
    agent_time = sum(1 for r in rows if r["invented"])
    base_time = sum(1 for r in rows if r["baseline_invented"])
    agent_miss = sum(1 for r in rows if r["datemiss"])
    base_miss = sum(1 for r in rows if r["baseline_datemiss"])
    base_had_time = sum(1 for r in rows if TIME_RE.search(r["baseline"] or ""))
    avg_ms = sum(r["latency_ms"] for r in rows) / total
    tokens = sum(r["tokens"] for r in rows)
    errors = [r for r in rows if r["error"]]
    draft_rows = [r for r in rows if r.get("draft_expected")]
    draft_hit = sum(1 for r in draft_rows if r.get("draft_hit"))

    cats = []
    for r in rows:
        if r["cat"] not in cats:
            cats.append(r["cat"])
    by_cat = []
    for cat in cats:
        sub = [r for r in rows if r["cat"] == cat]
        by_cat.append((cat, len(sub),
                       sum(1 for r in sub if r["tool_ok"]),
                       sum(1 for r in sub if r["verifiable"]),
                       sum(1 for r in sub if r["invented"] or r["fake"])))

    lines = ["# AI 助手评估报告\n",
             "样本：%d 条人工用例；对照组：同样的提问直连模型、不给任何工具与排片数据。\n" % total,
             "场次时间的判定以数据库中的真实排片为准：先按回答里提到的片名归属，"
             "再核对日期；全库都查不到的记为「凭空编造」，时间存在但不在所述那天的记为「日期错配」。\n",
             "## 汇总对比\n",
             "| 指标 | 带工具（本系统） | 无工具（直连模型） |",
             "|---|---|---|",
             "| 给出可核实的场次时间 | %d / %d | %d / %d |" % (agent_ok, total, base_ok, total),
             "| 回答中出现具体时间 | %d / %d | %d / %d |" % (
                 sum(1 for r in rows if TIME_RE.search(r["answer"] or "")), total, base_had_time, total),
             "| 编造不存在的影片名 | %d 处 | %d 处 |" % (agent_fake, base_fake),
             "| 凭空编造场次时间（全库查无此时间） | %d 条 | %d 条 |" % (agent_time, base_time),
             "| 日期错配（时间存在但不在所述那天） | %d 条 | %d 条 |" % (agent_miss, base_miss),
             "",
             "## 本系统其他指标\n",
             "| 指标 | 数值 |",
             "|---|---|",
             "| 工具调用命中率（期望的检索工具全部调用） | %.1f%% |" % tool_rate,
             "| 平均每次提问的工具调用次数 | %.1f |" % (sum(len([t for t in r["tools_used"] if t]) for r in rows) / total),
             "| 关键词命中率 | %.1f%% |" % kw_rate,
             "| 购票类生成有效草稿 | %d / %d |" % (draft_hit, len(draft_rows)),
             "| 平均端到端耗时 | %d ms |" % avg_ms,
             "| 累计 token | %d |" % tokens,
             "| 调用异常 | %d |" % len(errors),
             "",
             "## 分类统计\n",
             "| 类别 | 用例数 | 工具命中 | 可核实场次 | 含编造内容 |",
             "|---|---|---|---|---|"]
    for cat, n, t_ok, v_ok, bad in by_cat:
        lines.append("| %s | %d | %d | %d | %d |" % (cat, n, t_ok, v_ok, bad))
    lines += ["",
              "## 明细\n",
              "| # | 类别 | 提问 | 工具 | 关键词 | 可核实 | 日期错配 | 编造片名(带工具) | 编造片名(无工具) | 耗时 |",
              "|---|---|---|---|---|---|---|---|---|---|"]
    for r in rows:
        lines.append("| %d | %s | %s | %s | %s | %s | %s | %s | %s | %d ms |" % (
            r["id"], r["cat"], r["q"].replace("|", "/"),
            "✓" if r["tool_ok"] else "×",
            "✓" if r["kw_ok"] else "×",
            "✓" if r["verifiable"] else "—",
            "、".join(r["datemiss"]) or "—",
            "、".join(r["fake"]) or "—",
            "、".join(r["baseline_fake"]) or "—",
            r["latency_ms"]))
    if errors:
        lines.append("\n## 异常\n")
        for r in errors:
            lines.append("- #%d %s：%s" % (r["id"], r["q"], r["error"]))

    open(REPORT_PATH, "w", encoding="utf-8").write("\n".join(lines))

    print("\n=== 汇总 ===")
    print("工具命中 %.1f%% | 可核实场次 %d/%d vs %d/%d | 编造片名 %d vs %d | 凭空编造时间 %d 条 | 日期错配 %d 条"
          % (tool_rate, agent_ok, total, base_ok, total, agent_fake, base_fake, agent_time, agent_miss))
    print("购票草稿 %d/%d" % (draft_hit, len(draft_rows)))


if __name__ == "__main__":
    if "--recheck" in sys.argv:
        sys.exit(recheck())
    sys.exit(main())
