
from device import *
from urllib.request import urlopen

def quick_setup():
    launch()
    click("我的")
    click("设置")
    click("班级课表")
    click("快速课表")
    wait("登录学校校园门户")
    field(0,"480001")
    field(1,"badportal")
    back()
    click("登录")
    wait("学校认证失败，请检查账号和密码后重试")
    field(1,"portalpass",9)
    back()
    click("登录")
    wait("数据结构，明理楼101，第 1–2 节")
    print("PASS: native portal used separate student credentials; wrong password can be corrected",flush=True)

def relogin():
    if not matching(tree(),"门户登录已失效"):
        click("刷新当前周")
    doc=wait("门户登录已失效")
    assert "数据结构，明理楼101，第 1–2 节" in labels(doc),labels(doc)
    shot("05-expired-portal-with-cache",doc)
    click("重新登录")
    doc=wait("手机号")
    assert "请先获取验证码" in labels(doc),labels(doc)
    field(0,"13800000000")
    back()
    click("获取验证码")
    wait("重新获取验证码")
    field(1,"000000")
    back()
    click("登录")
    shot("06-portal-code-error",wait("验证码验证失败，请检查验证码或重新获取"))
    field(0,"13800000001",11)
    back()
    doc=wait("请先获取验证码")
    assert "验证码验证失败，请检查验证码或重新获取" not in labels(doc),labels(doc)
    assert len([n for n in doc.iter("node") if n.get("class")=="android.widget.EditText" and n.get("enabled")=="true"])==1
    shot("07-portal-after-mobile-edit",doc)
    back()
    doc=wait("门户登录已失效")
    assert "数据结构，明理楼101，第 1–2 节" in labels(doc),labels(doc)
    click("重新登录")
    field(0,"13800000001")
    back()
    click("获取验证码")
    wait("重新获取验证码")
    field(1,"123456")
    back()
    click("登录")
    doc=wait("数据结构，明理楼101，第 1–2 节")
    assert "门户登录已失效" not in labels(doc),labels(doc)
    shot("08-portal-renewed",doc)
    print("PASS: cached course survives expiry and cancellation; phone edit clears previous SMS challenge and error; SMS relogin resumes same schedule",flush=True)

def grants():
    with urlopen("http://127.0.0.1:8081/test/grant",timeout=3) as response:
        assert response.status==200
    sh("input","keyevent","HOME")
    launch()
    # A cold process revalidates the role while preserving the local student namespace.
    sh("am","force-stop","edu.csuft.sap")
    launch()
    sleep(3)
    doc=tree()
    if "跳过" in labels(doc):
        click("跳过")
    grants_finish()

def grants_finish():
    click("成绩")
    shot("09-academic-consent",wait("授权教务功能"))
    click("暂不使用")
    assert "授权教务功能" not in labels(wait("数据结构，明理楼101，第 1–2 节"))
    click("成绩")
    click("同意并使用")
    click("绑定教务账号")
    shot("10-academic-bind",wait("学校账号"))
    print("PASS: conditional access updates on grant; reject consent returns to timetable; accept reaches separate academic account binding",flush=True)

def bind():
    field(0,"470001")
    field(1,"wrong")
    back()
    click("绑定")
    shot("11-academic-bind-error",wait("教务账号密码错误"))
    field(1,"slowpass",5)
    back()
    click("绑定")
    wait("正在绑定教务账号")
    click("取消")
    sleep(5)
    doc=wait("绑定教务账号")
    assert "教务短信二次验证" not in labels(doc)
    click("绑定教务账号")
    field(0,"470001")
    field(1,"jwpass")
    back()
    click("绑定")
    wait("教务短信二次验证")
    field(0,"000000")
    back()
    click("验证")
    shot("12-academic-code-error",wait("短信验证码错误或已失效，请重新输入"))
    click("没收到？重新发送")
    shot("13-academic-resent",wait("验证码已重新发送"))
    field(0,"123456")
    back()
    click("验证")
    end=monotonic()+20
    while monotonic()<end:
        doc=wait("成绩")
        if not any(label in labels(doc) for label in ("教务短信二次验证","绑定教务账号")):
            break
    assert "教务短信二次验证" not in labels(doc)
    assert "绑定教务账号" not in labels(doc)
    shot("14-academic-grade-return",doc)
    print("PASS: academic credentials reject invalid attempt; cancelling a slow request returns to grade; MFA bad code, resend, success returns to grade",flush=True)

if __name__=="__main__":
    import sys
    for phase in sys.argv[1:]:
        globals()[phase]()



