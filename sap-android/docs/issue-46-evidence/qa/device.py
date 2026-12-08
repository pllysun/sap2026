
from pathlib import Path
from time import sleep, monotonic
import os
import re
import subprocess
import xml.etree.ElementTree as ET

root = Path(__file__).parent
evidence = Path(os.environ.get("SAP46_EVIDENCE", root / "run-output"))
evidence.mkdir(exist_ok=True)
adb = os.environ.get("SAP46_ADB", "adb")
serial = os.environ.get("SAP46_SERIAL", "emulator-5592")

def run(*args):
    return subprocess.check_output([adb,"-s",serial,*args], timeout=20)

def sh(*args):
    return run("shell",*map(str,args))

def tree():
    sh("uiautomator","dump","/sdcard/sap46.xml")
    return ET.fromstring(run("exec-out","cat","/sdcard/sap46.xml"))

def labels(doc):
    return [label for node in doc.iter("node") for label in (node.get("text"),node.get("content-desc")) if label]

def matching(doc, label):
    return [node for node in doc.iter("node") if label in (node.get("text"),node.get("content-desc"))]

def wait(label):
    end = monotonic()+15
    while monotonic()<end:
        doc = tree()
        if matching(doc,label):
            return doc
    raise AssertionError(f"Missing {label}: {labels(doc)}")

def bounds(node):
    return tuple(map(int,re.findall(r"\d+",node.get("bounds"))))

def tap(node):
    x1,y1,x2,y2 = bounds(node)
    sh("input","tap",(x1+x2)//2,(y1+y2)//2)

def click(label):
    candidates = matching(wait(label),label)
    tap(next((node for node in candidates if node.get("clickable")=="true"), candidates[-1]))
    sleep(.28)

def field(index, value, replace=0):
    fields = [x for x in tree().iter("node") if x.get("class")=="android.widget.EditText" and x.get("enabled")=="true"]
    tap(fields[index])
    if replace:
        sh("input","keyevent","KEYCODE_MOVE_END")
        sh("input","keyevent",*["KEYCODE_DEL"]*replace)
    sh("input","text",value)
    sleep(.2)

def back():
    sh("input","keyevent","4")
    sleep(.35)

def shot(name,doc=None):
    (evidence/(name+".png")).write_bytes(run("exec-out","screencap","-p"))
    if doc is not None:
        ET.ElementTree(doc).write(evidence/(name+".xml"),encoding="utf-8",xml_declaration=True)

def launch():
    sh("am","start","-n","edu.csuft.sap/.MainActivity")
    sleep(.8)

if __name__=="__main__":
    doc=tree()
    print(labels(doc))
    for n in doc.iter("node"):
        if n.get("clickable")=="true" or n.get("class")=="android.widget.EditText":
            print(n.get("text"),n.get("content-desc"),n.get("class"),n.get("bounds"),n.get("enabled"))

