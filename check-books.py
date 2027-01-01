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
            if node.get('clickable')!='true' or node.get('enabled')!='true':continue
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


for size,density in [('1080x2160',420),('1920x1200',240)]:
    adb('uninstall','studio.paper.workspace') if 'studio.paper.workspace' in adb('shell','pm','list','packages') else None
    adb('install','previous.apk')
    adb('shell','wm','size',size)
    adb('shell','wm','density',density)
    time.sleep(3)
    adb('shell','am','start','-W','-n','studio.paper.workspace/.Home')
    button('新建知识库')
    submit('Alpha')
    button('新建页面',False)
    adb('shell','input','keyevent','HOME')
    adb('install','-r','test.apk')
    assert 'versionName=0.6.31' in adb('shell','dumpsys','package','studio.paper.workspace')
    adb('shell','am','start','-W','-n','studio.paper.workspace/.Home')
    button('新建页面',False)
    print('UPGRADE_OK',size,flush=True)
    button('更多')
    button('管理知识库')
    button('移入回收站')
    button('Alpha')
    button('确认')
    button('新建知识库')
    submit('Alpha')
    button('新建页面',False)
    button('添加资料')
    button('添加附件到页面')
    button('新建页面并继续')
    submit('AttachmentPage')
    for k in range(20):
        time.sleep(1)
        window=adb('shell','dumpsys','window','windows')
        if any('documentsui' in l.lower() and ('mCurrentFocus' in l or 'Window #' in l or 'mFocusedApp' in l) for l in window.splitlines()):break
    else: raise AssertionError('file picker missing')
    print("BOOK_REUSE_AND_PICKER_OK",size,flush=True)

    adb('shell','input','keyevent','BACK')
    time.sleep(3)
    adb('shell','am','force-stop','studio.paper.workspace')
    adb('shell','am','start','-W','-n','studio.paper.workspace/.Home')
    for _ in range(6):
        time.sleep(1)
        adb('shell','uiautomator','dump','/sdcard/controls.xml')
        xml=adb('exec-out','cat','/sdcard/controls.xml')
        if 'AttachmentPage' in xml:break
    else: raise AssertionError('missing page after picker cancellation and restart')
    print('RESTART_OK',size,flush=True)
