"""MCP 도구가 돌려주는 오류 코드와 예외 (ADR-006: 오류는 결과로)."""

# 코드 하나 = Agent가 다르게 행동해야 하는 경우 하나             
INVALID_INPUT = "INVALID_INPUT"  # 입력을 고쳐서 다시 부르면 됨
NOT_FOUND = "NOT_FOUND"          # 대상이 없음, 다른 글로 넘어가면 됨
UPSTREAM = "UPSTREAM"            # OpenAI·MongoDB 실패, 재시도하거나 포기
INTERNAL = "INTERNAL"            # 예상 못 한 오류, 우리 코드 버그일 가능성


class ToolError(Exception):
    code = INTERNAL

    def __init__(self, reason: str):
        super().__init__(reason)
        self.reason = reason


class InvalidInput(ToolError):
    code = INVALID_INPUT


class NotFound(ToolError):
    code = NOT_FOUND


class Upstream(ToolError):
    code = UPSTREAM