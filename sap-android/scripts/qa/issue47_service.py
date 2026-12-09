"""Local HTTP service for issue #47. All users, courses, and feedback are fictional."""
import json
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

OWNER, STUDENT, OTHER, GUEST = "2026999999", "2026001001", "2026001002", "2026999998"
TERM = "2026-2027-1"
COURSE = "数据结构与算法设计"
OPTIONS = [{"id": 11, "title": "讲解清晰", "score": 95}, {"id": 12, "title": "非常清晰", "score": 100}]
MODES, REQUESTS, EVALUATED, ISSUES = {}, [], {}, []
LOCK = threading.Lock()


class Fixture(BaseHTTPRequestHandler):
    def reply(self, data=None, code=200, message=""):
        raw = json.dumps({"code": code, "msg": message, "message": message, "data": data}).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        try:
            self.wfile.write(raw)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def do_GET(self):
        self.dispatch()

    def do_POST(self):
        self.dispatch()

    def dispatch(self):
        url = urlsplit(self.path)
        path, params = url.path, parse_qs(url.query)
        body = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or "{}")
        if path == "/fixture/mode":
            with LOCK:
                MODES[body["route"]] = body
            return self.reply(True)
        if path == "/fixture/requests":
            with LOCK:
                return self.reply(list(REQUESTS))

        owner = self.headers.get("sap-token", "").removeprefix("issue47-")
        if path == "/api/auth/app/login":
            account = str(body.get("account") or body.get("studentId") or body.get("username") or "")
            if account not in (OWNER, GUEST):
                return self.reply(code=401, message="模拟账号无效")
            return self.reply({**self.user(account), "token": f"issue47-{account}"})
        if path.startswith("/api/auth/info"):
            return self.reply(self.user(owner)) if owner in (OWNER, GUEST) else self.reply(code=401)
        if path == "/api/app/latest":
            return self.reply({"versionCode": 155, "versionName": "2.8"})
        if path.startswith("/api/class-schedule/"):
            return self.reply([])
        route = f"{self.command} {path}"
        account = params.get("account", [body.get("account")])[0]
        with LOCK:
            mode = MODES.get(route, {})
            REQUESTS.append({"route": route, "owner": owner, "account": account, "query": params, "body": body})
        if path.startswith("/api/jw/"):
            if owner != OWNER:
                return self.reply(code=403, message="当前账号无教务权限")
            if path == "/api/jw/accounts":
                return self.reply([{"account": STUDENT, "remark": "测试教务 A"}, {"account": OTHER, "remark": "测试教务 B"}])
            if path == "/api/jw/status":
                return self.reply({"bound": True, "account": STUDENT, "count": 2})
            if account not in (STUDENT, OTHER):
                return self.reply(code=403, message="该教务账号未绑定")
        if path.startswith("/api/app/feedback/") and owner not in (OWNER, GUEST):
            return self.reply(code=401, message="请登录后提交反馈")
        time.sleep(mode.get("delay", 0))
        if mode.get("result") == "failure":
            return self.reply(code=503, message=mode.get("message", "模拟服务暂不可用，请稍后重试"))
        if mode.get("result") == "quota":
            return self.reply(code=429, message="今天的提交次数已用完，请明天再试")
        empty = mode.get("result") == "empty"
        if path.startswith("/api/jw/"):
            return self.academic(path, account, params, body, empty, mode.get("result"))
        if path == "/api/app/feedback/issues":
            if self.command == "GET":
                with LOCK:
                    return self.reply({"records": list(ISSUES), "total": len(ISSUES)})
            if len(body.get("title", "")) < 4 or len(body.get("content", "")) < 10:
                return self.reply(code=400, message="反馈内容不完整")
            with LOCK:
                issue = dict(id=len(ISSUES) + 470, title=body["title"], content=body["content"],
                             category=body["category"], categoryText="问题反馈", status="OPEN",
                             mine=True, canComment=True, canClose=True, reporterName="演示学生")
                ISSUES.append(issue)
            return self.reply(issue)
        return self.reply(code=404, message="该接口没有配置模拟数据")

    @staticmethod
    def user(owner):
        return dict(user=dict(id=int(owner[-3:]), studentId=owner, nickname="演示学生"),
                    roles=[4], appAccessLevel=2 if owner == OWNER else 1)

    def academic(self, path, account, params, body, empty, result):
        course = COURSE if account == STUDENT else "离散数学"
        term = dict(value=TERM, label="2026-2027 学年第一学期", current=True)
        selector = params.get("taskId") or params.get("term")
        round_id = int(selector[0] if selector else body.get("taskId") or 4701)
        with LOCK:
            evaluated = EVALUATED.get((account, round_id))
        if path == "/api/jw/schedule":
            return self.reply(dict(term=TERM, terms=[term], weekdays=[], remarks=[], courses=[],
                                   semesterStartDate="2026-08-31"))
        if path == "/api/jw/terms":
            return self.reply([term])
        if path == "/api/jw/grades":
            return self.reply([] if empty else [dict(courseName=course, score="95", credit="4",
                                                     gradePoint="4.0", term=TERM)])
        if path == "/api/jw/exams":
            return self.reply([] if empty else [dict(courseName=course, time="2026-12-10 09:00–11:00",
                                                     room="实验楼 B201", seat="12", admissionTicket="QA-47")])
        if path == "/api/jw/eval/list":
            if round_id == 4702:
                empty = True
            task = dict(taskId=round_id, courseId=47, courseName=course, teacher="示例教师",
                        evaluated=evaluated == "success", status={None: 0, "success": 1, "pending": 2}[evaluated])
            return self.reply(dict(taskId=round_id, tasks=[] if empty else [task], rounds=[
                dict(id=4701, name="2026 年秋季评教", status="进行中"), dict(id=4702, name="2025 年秋季评教"),
            ]))
        if path == "/api/jw/eval/form":
            return self.reply(dict(taskId=round_id, courseId=47, courseName=course, maxTotal=100, questions=[
                dict(indexId=1, order=1, type="单选题", title="课上讲解是否清晰？", required=True,
                     scored=True, maxScore=100, options=OPTIONS),
            ]))
        if path in ("/api/jw/eval/submit", "/api/jw/eval/auto"):
            manual = path.endswith("submit")
            if manual and (body.get("courseId") != 47 or body.get("answers") != [{"indexId": 1, "optionId": 11}]):
                return self.reply(code=400, message="提交的答案与预期不符")
            outcome = "pending" if result == "pending" else "success"
            with LOCK:
                if (account, round_id) in EVALUATED:
                    return self.reply(code=409, message="该课程已经提交")
                EVALUATED[account, round_id] = outcome
            payload = dict(courseId=47, courseName=course, success=outcome == "success",
                           pending=outcome == "pending", score="95" if manual else "100")
            return self.reply(payload if manual else [payload])
        return self.reply(code=404, message="该教务接口没有配置模拟数据")


if __name__ == "__main__":
    ThreadingHTTPServer(("127.0.0.1", 18447), Fixture).serve_forever()
