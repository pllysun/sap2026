
import json
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit

accounts = set()
member_enabled = False

class Fixture(BaseHTTPRequestHandler):
    def respond(self, code=200, data=None, message=None):
        payload = json.dumps(dict(code=code, data=data, message=message), ensure_ascii=False).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        try:
            self.wfile.write(payload)
        except (ConnectionResetError, BrokenPipeError):
            pass

    def serve(self):
        global member_enabled
        path = urlsplit(self.path).path
        token = self.headers.get("sap-token")
        count = int(self.headers.get("Content-Length", "0"))
        body = json.loads(self.rfile.read(count)) if count else {}
        print(self.command, path, "signed=" + str(bool(token)), flush=True)
        owner = "460002" if token == "fixture-460002" else "460001"
        def profile(uid):
            member = uid == "460002" or member_enabled
            return dict(user=dict(studentId=uid, name="验收样例 " + uid),
                        token="fixture-" + uid, roles=[3 if member else 4], appAccessLevel=2 if member else 0)
        if path == "/api/auth/app/login":
            uid = body.get("studentId")
            if uid in ("460001", "460002") and body.get("password") == "goodpass":
                return self.respond(data=profile(uid))
            return self.respond(400, message="学号或密码错误")
        if path == "/test/grant":
            member_enabled = True
        if path in ("/api/auth/info", "/api/auth/info/light"):
            return self.respond(data=profile(owner)) if token else self.respond(401, message="请先登录")
        if path == "/api/jw/bind":
            assert token and (member_enabled or owner == "460002")
            assert body.get("account") == "470001"
            if body.get("password") == "slowpass":
                time.sleep(7)
                return self.respond(data=dict(needMfa=True, challengeId="cancelled", phone="139****7000"))
            if body.get("password") != "jwpass":
                return self.respond(400, message="教务账号密码错误")
            return self.respond(data=dict(needMfa=True, challengeId="fixture-jw", phone="139****0001"))
        if path == "/api/jw/bind/mfa/resend":
            assert body.get("challengeId") == "fixture-jw"
            return self.respond(data={})
        if path == "/api/jw/bind/mfa":
            assert body.get("challengeId") == "fixture-jw"
            if body.get("code") != "123456":
                return self.respond(400, message="短信验证码错误或已失效，请重新输入")
            accounts.add(owner)
            return self.respond(data={})
        if path == "/api/jw/accounts":
            return self.respond(data=[dict(account="470001")] if owner in accounts else [])
        if path == "/api/jw/status":
            return self.respond(data=dict(bound=owner in accounts, account="470001" if owner in accounts else None))
        if path == "/api/jw/schedule":
            return self.respond(data=dict(term="2026-2027-1", weekdays=[], courses=[]))
        if path == "/api/ping":
            return self.respond(data="ok")
        if path.startswith("/api/app/latest"):
            return self.respond(data=dict(versionCode=0))
        if path in ("/api/academic-calendar", "/api/jw/grades", "/api/jw/terms", "/api/jw/exams") or "announcement" in path:
            return self.respond(data=[])
        return self.respond(data={})

    do_GET = do_POST = serve

ThreadingHTTPServer(("127.0.0.1",8081), Fixture).serve_forever()

