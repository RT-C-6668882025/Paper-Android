import subprocess as sp, re, time, xml.etree.ElementTree as ET

def adb(*args):
    return sp.check_output(['adb',*map(str,args)],timeout=35).decode('utf8','replace')

def button(name, tap=True):
    for _ in range(6):
        time.sleep(1)
        adb('shell','uiautomator','dump','/sdcard/controls.xml')
        root=ET.fromstring(adb('exec-out','cat','/sdcard/controls.xml'))
        for node in root.iter('node'):
            if name not in (node.get('text'),node.get('content-desc')):continue
            if node.get('clickable')!='true' or node.get('enabled')!='true':continue
            x,y,r,b=map(int,re.findall(r'\d+',node.get('bounds')))
            if r<=x or b<=y: continue
            print(name,node.get('bounds'),flush=True)
            if tap: adb('shell','input','tap',(x+r)//2,(y+b)//2)
            return
    raise AssertionError(name+" missing")

adb('install','test.apk')
for size,density in [('1080x2160',420),('1920x1200',240)]:
    adb('shell','am','force-stop','studio.paper.workspace')
    adb('shell','wm','size',size)
    adb('shell','wm','density',density)
    time.sleep(3)
    adb('shell','am','start','-W','-n','studio.paper.workspace/.Home')
    button('更多')
    button('连接 AI')
    button('复制 MCP 地址',False)
    button('知识库权限',False)
    print("COPY_VISIBLE",size,density,flush=True)
