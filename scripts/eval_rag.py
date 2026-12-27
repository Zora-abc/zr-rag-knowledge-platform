#!/usr/bin/env python3
"""离线评测脚本：对同一组用例跑 VECTOR / HYBRID / HYBRID_RERANK 三种策略，
输出 Recall@3、Recall@5、MRR、引用准确率、拒答准确率、忠实度与平均延迟对照报告。
仅使用 Python 标准库。

用法：
    python scripts/eval_rag.py
    python scripts/eval_rag.py --base-url http://127.0.0.1:8081 --output docs/评测报告.md
"""
import argparse
import json
import math
import sys
import time
import urllib.request
from pathlib import Path

STRATEGIES = ["VECTOR", "HYBRID", "HYBRID_RERANK"]
ROOT = Path(__file__).resolve().parent.parent


def post_json(url, payload, timeout=60):
    data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(
        url, data=data, headers={"Content-Type": "application/json; charset=utf-8"}, method="POST"
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8"))


def chunk_hit_gold(chunk, gold_keywords):
    if not gold_keywords:
        return False
    content = chunk.get("content", "")
    hits = sum(1 for k in gold_keywords if k in content)
    return hits >= math.ceil(len(gold_keywords) / 2)


def evaluate_case(case, resp):
    data = resp.get("data") or {}
    chunks = data.get("retrieved") or []
    answer = data.get("answer") or ""
    refused = bool(data.get("refused"))
    citations = data.get("citations") or []
    gold = case.get("gold_keywords") or []
    must = case.get("must_contain") or []
    should_refuse = bool(case.get("should_refuse"))

    hit_rank = None
    if gold and not should_refuse:
        for idx, c in enumerate(chunks, start=1):
            if chunk_hit_gold(c, gold):
                hit_rank = idx
                break
    hit3 = hit_rank is not None and hit_rank <= 3
    hit5 = hit_rank is not None and hit_rank <= 5

    citation_ok = None
    if not should_refuse and not refused and citations:
        cited_chunks = [chunks[c["index"] - 1] for c in citations
                        if 1 <= c["index"] <= len(chunks)]
        citation_ok = bool(cited_chunks) and any(
            any(k in (c.get("content") or "") for k in gold) for c in cited_chunks
        ) if gold else True

    refusal_ok = (refused == should_refuse)
    # 拒答题不计入忠实度分母
    faithful = None if should_refuse else all(k in answer for k in must)
    latency = (data.get("debug") or {}).get("totalMs", 0)
    return {
        "hit3": hit3, "hit5": hit5, "rank": hit_rank,
        "citation_ok": citation_ok, "refusal_ok": refusal_ok,
        "faithful": faithful, "latency": latency,
    }


def ratio(items, key):
    vals = [r[key] for r in items if r[key] is not None]
    return sum(1 for v in vals if v) / len(vals) if vals else 0.0


def mrr(items):
    ranks = [r["rank"] for r in items if r["rank"] is not None]
    return sum(1.0 / k for k in ranks) / len(ranks) if ranks else 0.0


def avg_latency(items):
    return sum(r["latency"] for r in items) / len(items) if items else 0


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base-url", default="http://127.0.0.1:8081")
    parser.add_argument("--cases", default=str(ROOT / "docs" / "eval_cases.json"))
    parser.add_argument("--output", default=str(ROOT / "docs" / "评测报告.md"))
    args = parser.parse_args()

    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")

    cases = json.loads(Path(args.cases).read_text(encoding="utf-8"))
    ask_url = args.base_url.rstrip("/") + "/api/kb/ask"
    summary = {}

    for strategy in STRATEGIES:
        rows = []
        for case in cases:
            resp = post_json(ask_url, {"question": case["question"], "strategy": strategy})
            rows.append(evaluate_case(case, resp))
        summary[strategy] = {
            "case_count": len(cases),
            "recall_at_3": ratio(rows, "hit3"),
            "recall_at_5": ratio(rows, "hit5"),
            "mrr": mrr(rows),
            "citation_accuracy": ratio(rows, "citation_ok"),
            "refusal_accuracy": ratio(rows, "refusal_ok"),
            "faithfulness": ratio(rows, "faithful"),
            "avg_latency_ms": round(avg_latency(rows)),
        }
        print(f"[{strategy}] Recall@3={summary[strategy]['recall_at_3']:.2%} "
              f"Recall@5={summary[strategy]['recall_at_5']:.2%} "
              f"MRR={summary[strategy]['mrr']:.3f} "
              f"拒答准确率={summary[strategy]['refusal_accuracy']:.2%}")

    lines = [
        "# 检索与问答离线评测对照报告",
        "",
        f"评测用例数：{len(cases)} 条（事实定位 / 专有名词 / 多段综合 / 边界拒答）",
        "",
        "| 策略 | Recall@3 | Recall@5 | MRR | 引用准确率 | 拒答准确率 | 忠实度 | 平均延迟(ms) |",
        "|---|---:|---:|---:|---:|---:|---:|---:|",
    ]
    for s in STRATEGIES:
        m = summary[s]
        lines.append(
            f"| {s} | {m['recall_at_3']:.2%} | {m['recall_at_5']:.2%} | {m['mrr']:.3f} | "
            f"{m['citation_accuracy']:.2%} | {m['refusal_accuracy']:.2%} | "
            f"{m['faithfulness']:.2%} | {m['avg_latency_ms']} |"
        )
    lines += [
        "",
        "## 指标说明",
        "- Recall@K：TopK 检索结果覆盖用例关键事实的比例",
        "- MRR：首个正确命中排名的倒数均值",
        "- 引用准确率：输出引用编号指向正确分块的比例",
        "- 拒答准确率：知识库外问题正确拒答 + 库内问题未误拒答的比例",
        "- 忠实度：答案包含用例指定关键事实的比例",
        "",
        "> 注：默认 `local` 模式为零依赖哈希向量与确定性生成，用于验证全链路与策略对照；"
        "配置 `DASHSCOPE_API_KEY` 与 `DEEPSEEK_API_KEY` 后可切换真实 Embedding 与大模型重跑评测。",
    ]
    out = Path(args.output)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"报告已写入：{out}")


if __name__ == "__main__":
    main()
