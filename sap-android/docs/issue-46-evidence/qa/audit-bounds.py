
from pathlib import Path
import re
import xml.etree.ElementTree as E
p=Path(__file__).resolve().parents[1] / "native"
for f in sorted(p.glob("*.xml")):
    nodes=list(E.parse(f).getroot().iter('node'))
    if '320dp' in f.name:
        density=540/160
    else:
        density=420/160
    checked=[]
    for n in nodes:
        if n.get('clickable')!='true':
            continue
        x1,y1,x2,y2=map(int,re.findall(r'\d+',n.get('bounds')))
        label=n.get('text') or n.get('content-desc') or ' / '.join(
            child.get('text') or child.get('content-desc') for child in n.iter('node')
            if child.get('text') or child.get('content-desc'))
        if label in ('重新登录','绑定','验证','取消','登录','显示密码','获取验证码','没收到？重新发送','同意并使用','暂不使用'):
            checked.append(f'{label}={((x2-x1)/density):.0f}×{((y2-y1)/density):.0f}dp')
    print(f.stem, ', '.join(checked))

