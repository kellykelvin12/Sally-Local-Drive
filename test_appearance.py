import os,tempfile,threading
from pathlib import Path
import accounts,receiver,web_drive
from werkzeug.serving import make_server
from playwright.sync_api import sync_playwright
with tempfile.TemporaryDirectory() as tmp, sync_playwright() as pw:
    os.environ['USERPROFILE']=tmp
    root=Path(tmp)/'Backup'
    root.mkdir()
    ctx,pin,_=receiver.identity(Path(tmp)/'cert')
    db=accounts.Accounts(root,pin)
    db.ensure_index=lambda root:None
    db.add('owner','test-password',True)
    server=make_server('127.0.0.1',0,web_drive.create_app(root,db),ssl_context=ctx,threaded=True)
    threading.Thread(target=server.serve_forever,daemon=True).start()
    base='https://127.0.0.1:'+str(server.server_port)
    browser=pw.chromium.launch()
    p=browser.new_page(ignore_https_errors=True,viewport={'width':360,'height':800})
    p.on('pageerror',lambda err:print(err))
    p.goto(base+'/login')
    p.select_option('#theme','Dark')
    p.select_option('#accent','Teal')
    p.fill('input[name=name]','owner')
    p.fill('input[name=password]','test-password')
    p.click('form button')
    p.wait_for_url(base+'/')
    for path in ['/family','/?tab=about','/studio','/']:
        p.goto(base+path)
        assert p.locator('html[data-dark]').count()==1 and p.input_value('#accent')=='Teal'
        if 'about' in path:
            p.click('summary')
            assert p.locator('.contact a').count()==5
        for w in [320,375,580,760,1200]:
            p.set_viewport_size({'width':w,'height':850})
            print(path,w,p.evaluate('document.documentElement.scrollWidth'))
            if path=='/family':
                a,b,c=[field.bounding_box() for field in p.locator('.member input:not([type=hidden])').all()]
                assert c['y']>b['y']+b['height']
                if w<581:assert b['y']>a['y']+a['height']
                if w in [375,760]:p.locator('.member').screenshot(path='build/form'+str(w)+'.png')
            if 'about' in path and w==375:p.locator('.about').screenshot(path='build/about375.png')
    import creations
    for i in range(4):
        creations.store(root,["Trip"],f"story-{i}.txt",str(i).encode())
    p.goto(base+"/?folder=Trip")
    p.locator('.row .grow a').first.click()
    first=p.locator('h1').inner_text()
    p.wait_for_load_state("networkidle")
    print(p.locator("a[rel]").all_inner_texts())
    p.keyboard.press("ArrowRight")
    p.wait_for_selector("a[rel=prev]",timeout=5000)
    assert first!=p.locator('h1').inner_text()
    p.locator('a[rel=prev]').click()
    assert first==p.locator('h1').inner_text()
    p.get_by_text('‹ Back',exact=True).click()
    assert p.locator('h1').inner_text()=='Trip'
    p.goto(base+'/studio?mode=upload')
    form=p.locator('form[enctype="multipart/form-data"]').first
    form.locator('input[type=file]').set_input_files(dict(name="upload.txt",mimeType="text/plain",buffer=b"test"))
    form.locator('button[value=upload]').click()
    p.wait_for_timeout(2000)
    assert (root/"Uploads"/"upload.txt").read_bytes()==b"test"
    print("Browser navigation and upload passed")
    p.goto(base+"/?folder=Trip")
    p.locator('.choose').click()
    assert '4 selected' in p.locator('.total').inner_text()
    p.fill('input[name=destination]','Mirror')
    p.click('button[value=duplicate]')
    p.wait_for_load_state('networkidle')
    assert (root/"Mirror"/"Trip"/"story-0.txt").read_bytes()==b"0"
    p.goto(base+"/?folder=Trip")
    p.locator('.choose').click()
    p.once('dialog',lambda d:d.accept())
    p.click('button[value=trash]')
    p.wait_for_url(base+'/batch')
    assert p.locator('input[name=key]').count()==4
    for box in p.locator('input[name=key]').all():box.check()
    p.click('button[value=recover]')
    p.wait_for_load_state("networkidle")
    assert (root/"Trip"/"story-0.txt").read_bytes()==b"0"
    print("Selection, copy, trash and recovery passed")
    browser.close()
    server.shutdown()
