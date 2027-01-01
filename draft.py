import subprocess as sp, re, time, xml.etree.ElementTree as ET

def adb(*args):
    return sp.check_output(['adb',*map(str,args)],timeout=35).decode('utf8','replace')

def button(name, tap=True):
    for _ in range(6):
        time.sleep(1)
        adb('shell','uiautomator','dump','/sdcard/controls.xml')
        root=ET.fromstring(adb('exec-out','cat','/sdcard/controls.xml'))
        if name in ('新建知识库','新建页面'):
            actions=[n for n in root.iter('node') if '新建知识库' in (n.get('text'),n.get('content-desc')) and n.get('clickable')=='true']
            if not actions: continue
            assert len(actions)==1, (size,len(actions))
            print('SINGLE_CREATE_OK',size,name,flush=True)
        for node in root.iter('node'):
            if name not in (node.get('text').removeprefix('＋').strip(),node.get('content-desc')):continue
            if node.get('enabled')!='true':continue
            x,y,r,b=map(int,re.findall(r'\d+',node.get('bounds')))
            if r<=x or b<=y: continue
            print(name,node.get('bounds'),flush=True)
            if tap: adb('shell','input','tap',(x+r)//2,(y+b)//2)
            return
    print([(x.get('text'),x.get('content-desc')) for x in root.iter('node') if x.get('text') or x.get('content-desc')][:35],flush=True)
    raise AssertionError(name+" missing")

def submit(s):
    time.sleep(1.5)
    adb('shell','input','text',s)
    button('完成')



pdf=b'%PDF-1.4\n'
offsets=[]
for i,body in enumerate(['<< /Type /Catalog /Pages 2 0 R >>','<< /Type /Pages /Count 2 /Kids [3 0 R 4 0 R] >>']+['<< /Type /Page /Parent 2 0 R /MediaBox [0 0 400 600] /Resources << >> /Contents 5 0 R >>']*2+['<< /Length 4 >>\nstream\nq Q\nendstream'],1):
    offsets.append(len(pdf))
    pdf+=f'{i} 0 obj\n{body}\nendobj\n'.encode()
xref=len(pdf)
pdf+=b'xref\n0 6\n0000000000 65535 f \n'+b''.join(f'{x:010} 00000 n \n'.encode() for x in offsets)
pdf+=f'trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n'.encode()
open('Resume.pdf','wb').write(pdf)
adb('install','test.apk')
path='/sdcard/Download/Resume.pdf'
adb('push','Resume.pdf',path)
adb('shell','am','broadcast','-a','android.intent.action.MEDIA_SCANNER_SCAN_FILE','-d','file://'+path)
def launch():
    adb('shell','am','start','-W','-n','studio.paper.workspace/.Home')
    button('添加资料')
    button('导入图片或 PDF')
    button('Resume.pdf')
for size,density in [('1080x2160',420),('1920x1200',240)]:
    adb('shell','pm','clear','studio.paper.workspace')
    adb('shell','wm','size',size)
    adb('shell','wm','density',density)
    time.sleep(3)
    launch()
    button('下一页')
    button('编辑 PDF')
    button('文字')
    submit('ReviewNote')
    button('完成')
    button('已存本机',False)
    button('撤销')
    button('重做')
    button('已存本机',False)
    adb('shell','am','force-stop','studio.paper.workspace')
    launch()
    button('已存本机',False)
    button('2 / 2',False)
    button('导出 PDF',False)
    button('查看原件')
    button('返回编辑稿')
    button('已存本机',False)
    button('返回首页')
    button('添加资料',False)
    assert sp.check_output(['adb','exec-out','cat',path])==pdf
    print("DRAFT_RESUME_OK",size,flush=True)
