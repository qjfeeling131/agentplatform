"""LangGraph Runtime Adapter：把图谱工作流执行适配为平台统一运行协议。"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))

from runtimes.runtime_api import build_adapter_app
from runtimes.runtime_common import RemoteRuntimeAdapter, RuntimeAdapter


class LangGraphSimulator(RuntimeAdapter):
    engine = "LANGGRAPH"
    version = os.getenv("LANGGRAPH_ENGINE_VERSION", "0.2")

    def steps(self, record):
        def plan(rec):
            rec.add_event("NODE_START", {"node": "plan", "graph": "ticket_flow"})

        def retrieve(rec):
            rec.add_event("NODE_START", {"node": "retrieve", "graph": "ticket_flow"})
            rec.add_event("NODE_END", {"node": "retrieve", "documents": 3})

        def usage(rec):
            prompt_tokens = 780
            completion_tokens = 340
            rec.usage = {
                "prompt_tokens": prompt_tokens,
                "completion_tokens": completion_tokens,
                "total_tokens": prompt_tokens + completion_tokens,
                "model_provider": (rec.definition.get("model_config") or {}).get("provider", "dashscope"),
                "model_name": (rec.definition.get("model_config") or {}).get("model", "qwen-max"),
            }
            rec.add_event("TOKEN_USAGE", rec.usage)

        def generate(rec):
            rec.add_event("NODE_START", {"node": "generate", "graph": "ticket_flow"})
            message = (rec.input or {}).get("message", "")
            if "fail" in str(message).lower():
                raise RuntimeError("LangGraph 节点执行失败：检索服务不可用")
            rec.result = {
                "answer": f"[LangGraph] 工作流完成：{message or '空输入'}",
                "engine": "LANGGRAPH",
                "nodes": ["plan", "retrieve", "generate", "finish"],
            }
            rec.add_event("NODE_END", {"node": "generate", "answer": rec.result["answer"]})

        def finish(rec):
            rec.add_event("NODE_END", {"node": "finish", "graph": "ticket_flow"})

        return [plan, retrieve, usage, generate, finish]


def build():
    base_url = os.getenv("LANGGRAPH_BASE_URL", "").rstrip("/")
    if base_url:
        return RemoteRuntimeAdapter("LANGGRAPH", base_url,
                                    os.getenv("LANGGRAPH_ENGINE_VERSION", "0.2"))
    return LangGraphSimulator()


app = build_adapter_app("langgraph-adapter", build())
