from time import sleep
import struct
import sys
import native as n

GENERAL="恢复通用个性化"
APPEARANCE="恢复当前课表外观"

def rotate(value):
    n.shell("wm", "user-rotation", "lock", value)
    sleep(.6)

def wait_viewport(width, height):
    for _ in range(12):
        screenshot = n.run("exec-out", "screencap", "-p")
        observed = struct.unpack(">II", screenshot[16:24])
        if observed == (width, height):
            n.viewport = observed
            return
        sleep(.35)
    raise AssertionError((observed, (width, height)))

def check_actions(title, button):
    root=n.check(title)
    for label in ("取消",button):
        node=n.control(root,label)
        bound=n.bounds(node)
        assert bound[2]-bound[0]>=96 and bound[3]-bound[1]>=96, (label,bound)
    print(title, "按钮有效触控区至少 48 dp",flush=True)

def preview(name='personalization'):
    n.shell("am","force-stop",n.pkg)
    n.shell("am","start","-W","-n",n.activity,"--es","screen",name)
    sleep(.65)

try:
    if "--skip-compact" not in sys.argv:
        rotate(0)
        n.configure(640,1300,"2.0","yes")
        preview()
        n.reset_options()
        n.open_reset(GENERAL,"07-general-320dp-font200")
        check_actions(GENERAL+"？","恢复通用设置")
        n.tap("取消")
        n.open_reset(APPEARANCE,"08-appearance-320dp-font200")
        check_actions(APPEARANCE+"？","恢复当前外观")
        n.back()
    n.configure(750,1640,"1.3","no")
    preview()
    rotate(1)
    wait_viewport(1640,750)
    n.reset_options()
    n.open_reset(APPEARANCE,"09-appearance-landscape-820dp")
    check_actions(APPEARANCE+"？","恢复当前外观")
    n.back()
    n.open_reset(GENERAL,"10-general-landscape-820dp")
    check_actions(GENERAL+"？","恢复通用设置")
    n.back()

    rotate(0)
    n.configure()
    preview()
    n.tap("主体配色",scroll=True)
    n.tap("陶橙",scroll=True)
    n.reset_options()
    n.open_reset(APPEARANCE,"14-appearance-clay-405dp")
    check_actions(APPEARANCE+"？","恢复当前外观")
    n.shell("input","keyevent","61")
    sleep(.25)
    n.capture("11-keyboard-focus")
    service="com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService"
    n.shell("settings","put","secure","enabled_accessibility_services",service)
    n.shell("settings","put","secure","accessibility_enabled",1)
    sleep(3)
    assert "TalkBackService" in n.shell("dumpsys","accessibility")
    n.capture("12-talkback-dialog-title")
    n.back()
    n.capture("13-talkback-after-dismiss")
finally:
    n.shell("settings","delete","secure","enabled_accessibility_services")
    n.shell("settings","put","secure","accessibility_enabled",0)
    rotate(0)
    n.configure()
