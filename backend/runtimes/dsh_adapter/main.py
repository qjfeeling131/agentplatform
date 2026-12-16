"""DSH Runtime Adapter：把 DSH 引擎执行能力适配为平台统一运行协议。

Developer Preview 阶段未接入真实 DSH 服务时使用内置模拟执行；配置
DSH_BASE_URL 后可替换为真实引擎调用，协议与事件结构保持不变。
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__)))))

from runtimes.runtime_api import build_adapter_app
from runtimes.runtime_common import RemoteRuntimeAdapter, RuntimeAdapter


class DshSimulator(RuntimeAdapter):
    engine = "DSH"
    version = os.getenv("DSH_ENGINE_VERSION", "1.0-preview")

    def steps(self, record):
        def thinking(rec):
            rec.add_event("AGENT_THINKING", {"stage": "reasoning", "message": "解析用户意图"})

        def tool_call(rec):
            tools = (rec.definition.get("tools") or [])
            tool_name = tools[0] if tools else "knowledge_search"
            rec.add_event("TOOL_CALL", {"tool": tool_name, "arguments": {
                "query": (rec.input or {}).get("message", ""),
            }})
            rec.add_event("TOOL_RESULT", {"tool": tool_name, "success": True,
                                          "latency_ms": 120})

        def usage(rec):
            prompt_tokens = 620 + len(str(rec.input.get("message", ""))) * 2
            completion_tokens = 280
            rec.usage = {
                "prompt_tokens": prompt_tokens,
                "completion_tokens": completion_tokens,
                "total_tokens": prompt_tokens + completion_tokens,
                "model_provider": (rec.definition.get("model_config") or {}).get("provider", "deepseek"),
                "model_name": (rec.definition.get("model_config") or {}).get("model", "deepseek-chat"),
            }
            rec.add_event("TOKEN_USAGE", rec.usage)

        def answer(rec):
            message = (rec.input or {}).get("message", "")
            if "fail" in str(message).lower():
                raise RuntimeError("DSH 引擎执行失败：模型调用超时")
            rec.result = {
                "answer": f"[DSH] 已处理请求：{message or '空输入'}",
                "engine": "DSH",
                "steps": ["reasoning", "tool_call", "answer"],
            }
            rec.add_event("AGENT_MESSAGE", {"role": "assistant", "content": rec.result["answer"]})

        return [thinking, tool_call, usage, answer]


def build():
    base_url = os.getenv("DSH_BASE_URL", "").rstrip("/")
    if base_url:
        return RemoteRuntimeAdapter("DSH", base_url,
                                    os.getenv("DSH_ENGINE_VERSION", "1.0"))
    return DshSimulator()


app = build_adapter_app("dsh-adapter", build())
