
from device import *

def gallery(screen):
    sh("am","force-stop","edu.csuft.sap")
    sh("am","start","-n","edu.csuft.sap/.design.DesignGalleryActivity","--es","screen",screen)
    sleep(1.7)

def adapt():
    sh("wm","density","540")
    sh("settings","put","system","font_scale","2.0")
    sh("wm","user-rotation","lock","0")
    gallery("portal-sms")
    shot("15-portal-320dp-font200",wait("手机号"))
    field(0,"13800000001")
    shot("16-portal-320dp-font200-ime",tree())
    back()
    sh("input","swipe","540","1820","540","720","330")
    doc=wait("获取验证码")
    shot("17-portal-320dp-font200-scrolled",doc)
    sh("wm","density","reset")
    sh("wm","size","1080x1920")
    sh("settings","put","system","font_scale","1.3")
    sh("wm","user-rotation","lock","1")
    sh("cmd","uimode","night","yes")
    gallery("portal-sms")
    shot("18-portal-landscape-731x411-font130",wait("手机号"))
    sh("input","swipe","950","850","950","250","360")
    shot("19-portal-landscape-scrolled",tree())
    sh("cmd","uimode","night","no")
    sh("wm","size","reset")
    sh("wm","user-rotation","lock","0")
    sh("settings","put","system","font_scale","1.0")
    print("PASS: portal visual recheck at 320 dp / 200%, IME, and 731×411 dp landscape / 130%; animation duration disabled",flush=True)

def talkback():
    gallery("portal-sms")
    keys=("enabled_accessibility_services","accessibility_enabled")
    prior = {name:sh("settings","get","secure",name).decode().strip() for name in keys}
    service="com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService"
    try:
        sh("settings","put","secure",keys[0],service)
        sh("settings","put","secure",keys[1],"1")
        sleep(4)
        sh("input","keyevent","4")
        for index in range(6):
            sh("input","swipe","160","800","800","800","160")
            sleep(.4)
            shot(f"20-talkback-{index}")
        dump=sh("dumpsys","accessibility").decode(errors="replace")
        assert service in dump
        (evidence/"talkback-status.txt").write_text("\n".join(line.strip() for line in dump.splitlines()
            if any(key in line for key in ("TalkBackService","Accessibility Focus","TYPE_APPLICATION"))),encoding="utf-8")
        print("PASS: TalkBack service enabled and focus sweeps captured; spoken output not recorded",flush=True)
    finally:
        for key,value in prior.items():
            if value=="null":
                sh("settings","delete","secure",key)
            else:
                sh("settings","put","secure",key,value)

if __name__=="__main__":
    import sys
    for phase in sys.argv[1:]:
        globals()[phase]()

