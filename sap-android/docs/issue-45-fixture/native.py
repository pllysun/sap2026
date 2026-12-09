from pathlib import Path
from time import sleep
import json
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

adb = [os.environ.get("ADB", "adb"), "-s", os.environ["ANDROID_SERIAL"]]
pkg = "edu.csuft.sap.issue45qa"
activity = pkg + "/edu.csuft.sap.design.DesignGalleryActivity"
directory = Path(os.environ.get("ISSUE45_EVIDENCE", "issue-45-evidence"))
directory.mkdir(exist_ok=True)
viewport = (810, 1740)

def run(*args):
    return subprocess.check_output(adb + list(args), stderr=subprocess.STDOUT, timeout=35)

def shell(*args):
    return run("shell", *map(str, args)).decode("utf-8", "replace").strip()

def node_labels(node):
    return (node.get("text", ""), node.get("content-desc", ""))

def tree():
    for _ in range(3):
        shell("uiautomator", "dump", "/sdcard/issue45.xml")
        raw = run("exec-out", "cat", "/sdcard/issue45.xml")
        if b"<?xml" in raw:
            return ET.fromstring(raw[raw.index(b"<?xml"):])
    raise RuntimeError("No Android accessibility tree")

def bounds(node):
    return tuple(int(value) for value in re.findall(r"\d+", node.get("bounds")))

def match(root, label):
    return [node for node in root.iter("node") if label in node_labels(node)]

def control(root, label, edge=False):
    parents = {child: parent for parent in root.iter() for child in parent}
    for node in match(root, label):
        while node.get("clickable") != "true" and node in parents:
            node = parents[node]
        if node.get("clickable") == "true" and node.get("enabled") == "true":
            x, y, r, b = bounds(node)
            if r > x and (edge or b - y >= 57):
                return node
    return None

def swipe(up=True):
    w,h = viewport
    x = round(w*.85)
    y1,y2 = round(h*.82),round(h*.37)
    if not up:
        y1,y2 = y2,y1
    shell("input","swipe",x,y1,x,y2,340)
    sleep(.25)

def tap(label, scroll=False, edge=False):
    for index in range(12 if scroll else 3):
        root = tree()
        node = control(root,label,edge)
        if node is not None:
            x, y, r, b = bounds(node)
            shell("input", "tap", (x+r)//2, (y+b)//2)
            sleep(.3)
            return node
        if scroll:
            swipe()
    raise AssertionError((label, [s for n in root.iter("node") for s in node_labels(n) if s]))

def check(label, contains=False):
    root = tree()
    names = [s for n in root.iter("node") for s in node_labels(n) if s]
    assert any(label in name if contains else label==name for name in names), (label,names)
    return root

def back():
    shell("input","keyevent",4)
    sleep(.4)

def start(mode, seed=False):
    shell("am","force-stop",pkg)
    shell("am","start","-W","-n",activity,"--es","screen","issue45-"+mode,"--ez","seed",str(seed).lower())
    sleep(.65)

def reboot(mode):
    before=shell("pidof",pkg)
    start(mode)
    assert shell("pidof",pkg) != before

def configure(w=810,h=1740,font="1.0",night="no"):
    global viewport
    viewport=(w,h)
    shell("wm","size",f"{w}x{h}")
    shell("wm","density",320)
    shell("settings","put","system","font_scale",font)
    shell("cmd","uimode","night",night)
    for scale in ("window_animation_scale","transition_animation_scale","animator_duration_scale"):
        shell("settings","put","global",scale,0)
    sleep(.35)

def capture(name):
    (directory / (name + ".png")).write_bytes(run("exec-out","screencap","-p"))

def preferences(name):
    doc=ET.fromstring(shell("run-as",pkg,"cat",f"shared_prefs/{name}.xml"))
    return {node.get("name"): node.get("value",node.text) for node in doc}

def stored():
    return json.loads(preferences("sap_schedule")["root_v4"])

def layout():
    return preferences("sap_personalization")["week_layout"]

def theme():
    return preferences("sap_theme")

def normal_settings_profiles():
    root=stored()
    return root["accounts"]["issue45-class\x1f__class__:45-class"], root["accounts"]["issue45-class\x1f__class__:45-other"], root["displaySettings"]

def personal(entry="schedule"):
    if entry=="schedule":
        tap("课表设置")
    else:
        tap("我的")
        tap("设置")
    tap("个性化",scroll=True)
    check("实时预览")

def reset_options():
    tap("恢复默认",scroll=True)

def open_reset(name, capture_name=None, inspect=True):
    tap(name,scroll=True)
    if inspect:
        check(name+"？")
    if capture_name:
        capture(capture_name)

def standard():
    configure()
    start("class",seed=True)
    original, other, shared = normal_settings_profiles()
    assert original["profiles"][0]["settings"]["cardFontSize"] == 16
    old_layout, old_theme=layout(),theme()
    assert old_theme["palette"]=="Mist" and "accent" in old_theme
    personal()
    reset_options()
    open_reset("恢复通用个性化","01-general-confirm-405dp")
    tap("取消")
    open_reset("恢复当前课表外观","02-appearance-confirm-405dp")
    back()
    assert normal_settings_profiles()==(original,other,shared)
    assert layout()==old_layout and theme()==old_theme
    print("标准课表：两个取消路径（点取消、系统返回）未写任何设置",flush=True)
    open_reset("恢复通用个性化")
    tap("恢复通用设置")
    assert theme()=={"palette":"Forest"} and layout()!=old_layout
    assert normal_settings_profiles()==(original,other,shared)
    reboot("class")
    check("第 6 周",contains=True)
    assert theme()=={"palette":"Forest"} and normal_settings_profiles()==(original,other,shared)
    print("标准课表：通用确认、强停重启，三项通用设置正确，课表外观和数据保留",flush=True)
    personal("profile")
    reset_options()
    open_reset("恢复当前课表外观")
    tap("恢复当前外观")
    now, current_other, current_shared = normal_settings_profiles()
    changed=now["profiles"][0]
    assert changed["hasLocalAppearance"] and changed["settings"]["cardFontSize"]==0
    assert changed["settings"]["rowHeight"]==0 and changed["settings"]["cardCornerRadius"]==0
    assert not changed["settings"].get("backgroundImagePath")
    assert unchanged_fields(original) == unchanged_fields(now)
    assert current_other==other and current_shared==shared and theme()=={"palette":"Forest"}
    saved=normal_settings_profiles()
    background=shared["backgroundImagePath"]
    available=shell("run-as",pkg,"ls",background)
    assert "issue45-shared.jpg" in available, available
    reboot("class")
    personal()
    reset_options()
    assert normal_settings_profiles()==saved and theme()=={"palette":"Forest"}
    capture("03-class-after-restart-405dp")
    print("标准课表：从我的入口单独恢复，再从课表入口复核。重启后其他课表、共享背景、课表数据均可用",flush=True)

def unchanged_fields(account):
    copied=json.loads(json.dumps(account))
    for profile in copied["profiles"]:
        profile.pop("hasLocalAppearance",None)
        settings=profile.pop("settings")
        profile["termSettings"]={k:settings[k] for k in ("semesterStartDate","semesterStartDateManual","totalWeeks")}
    return copied

def without():
    configure()
    start("none",seed=True)
    personal("profile")
    reset_options()
    root=tree()
    if not match(root,"恢复通用个性化"):
        swipe()
        root=check("恢复通用个性化")
    assert not match(root,"恢复当前课表外观")
    capture("04-no-current-schedule-405dp")
    open_reset("恢复通用个性化")
    tap("恢复通用设置")
    reboot("none")
    assert theme()=={"palette":"Forest"}
    personal("profile")
    reset_options()
    assert not match(tree(),"恢复当前课表外观")
    print("无当前课表：外观入口隐藏，通用确认仍生效并跨重启保留",flush=True)

def show_font(label):
    for _ in range(12):
        root=tree()
        if match(root,label):
            return
        swipe()
    check(label)

def quick():
    configure()
    start("quick",seed=True)
    check("快速课表实验 学生 A",contains=True)
    original_layout, original_theme = layout(),theme()
    personal()
    tap("当前课表外观",scroll=True)
    show_font("16 sp")
    tap("恢复默认",scroll=True)
    open_reset("恢复当前课表外观","05-quick-appearance-405dp")
    tap("恢复当前外观")
    assert layout()==original_layout and theme()==original_theme
    reboot("quick")
    check("快速课表实验 学生 A",contains=True)
    personal()
    tap("当前课表外观",scroll=True)
    show_font("11 sp")
    capture("06-quick-after-restart-405dp")
    back()
    tap("当前学生账号")
    tap("学生 B")
    tap("个性化",scroll=True)
    tap("当前课表外观",scroll=True)
    show_font("16 sp")
    print("快速课表：学生 A 的默认外观跨重启保留，学生 B 仍是原字号，通用偏好与缓存课程保留",flush=True)

if __name__ == "__main__":
    {"class":standard,"none":without,"quick":quick}[sys.argv[1]]()
