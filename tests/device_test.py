#!/usr/bin/env python3
"""Plays File by File on an emulator with throwaway files and checks the answers against what was really made.
Usage: python3 tests/device_test.py APP.apk SCREENSHOT_FOLDER [part ...]   Parts run in order; the default is all of them.
Only ever use this on an emulator: it needs root and fills the storage with test files. It refuses to run on a real phone."""
import sys, os, re, json, time, subprocess, pathlib
import xml.etree.ElementTree as ET
HERE=pathlib.Path(__file__).parent; APK,SHOTS=sys.argv[1],pathlib.Path(sys.argv[2]); SHOTS.mkdir(parents=True,exist_ok=True); WORK=SHOTS.parent/'fbf-test-files'
PKG=os.environ.get('FBF_PACKAGE','com.kralnugames.filebyfile.test'); ADB=os.environ.get('ADB','adb'); fails=0; t0=time.time(); N=[0]
def adb(*a,t=170,raw=False): r=subprocess.run([ADB,*a],capture_output=True,timeout=t); return r.stdout if raw else r.stdout.decode(errors='replace')
def sh(c,t=120): return adb('shell',c,t=t)
def ok(c,m):
    global fails; print(f"[{time.time()-t0:4.0f}s] {'ok  ' if c else 'FAIL'} {m}",flush=True); fails+=not c
    if not c: shot('FAIL')
def shot(n): N[0]+=1; (SHOTS/f'{N[0]:02}-{n}.png').write_bytes(adb('exec-out','screencap','-p',raw=True))
def walk(e,up,out):
    """Every node with its bounds, plus the bounds of the nearest button around it that is in view."""
    for n in e:
        b=list(map(int,re.findall(r'-?\d+',n.attrib['bounds']))); out.append((n.attrib['text'] or n.attrib['content-desc'],b,n.attrib,up)); walk(n,b if b[3]>b[1] and n.attrib.get('clickable')=='true' else (up if b[3]<=b[1] else None),out)
def nodes():
    for _ in range(6):
        x=adb('exec-out','uiautomator','dump','/dev/tty'); i=x.find('<?xml')
        if i>=0:
            out=[]; walk(ET.fromstring(x[i:x.rfind('</hierarchy>')+12]),None,out)
            if API==33: # Android 13's tool gives no size to anything near the bottom, its own apps' buttons included. If the button around it is partly in view, aim just below that.
                low=max((b[3] for _,b,_,_ in out),default=0); out=[(t,[up[0],low+15,up[2],size()[1]-140] if up and b[3]-b[1]<8 and low+20<size()[1]-140 else b,a,up) for t,b,a,up in out]
            return [(t,b,a) for t,b,a,_ in out]
        time.sleep(.7)
    return []
def texts(): return [t for t,_,_ in nodes() if t]
def mid(b): return (b[0]+b[2])//2,(b[1]+b[3])//2
def xy(p): sh(f'input tap {p[0]} {p[1]}'); time.sleep(.5)
def wait(rx,secs=60,gone=False):
    end=time.time()+secs
    while True:
        m=[(t,b) for t,b,_ in nodes() if t and re.search(rx,t)]
        if bool(m)!=gone: return m[0] if m else True
        if time.time()>end: return None
        time.sleep(.5)
def tap(rx,secs=20):
    m=wait(rx,secs)
    if m and m[1][3]-m[1][1]<8: print(f'     "{m[0]}" is off the screen, so scrolling to it'); m=scroll_to(rx)
    if not m: ok(False,f'could not find "{rx}" in {texts()[:30]}'); where(); raise SystemExit(1)
    LAST[:]=[m[0],m[1]]; xy(mid(m[1])); return m[0]
LAST=[]
API=int(sh('getprop ro.build.version.sdk') or 0)
def where():
    """What was in the way when a tap seems to have done nothing."""
    print('     last tap:',LAST,'screen',size()); w=sh('dumpsys window windows'); print('     windows:',' '.join(re.findall(r'Window #\d+ Window\{\S+ \S+ ([^}]+)\}',w))[:400]); print('     focus:',sh('dumpsys window | grep mCurrentFocus').strip()[:120])
    if LAST:
        x,y=mid(LAST[1]); i=sh('dumpsys input'); print('     touchable there:',[(n[-60:],r) for n,r in re.findall(r"name='?([^,'\n]+)'?,[^\n]*?touchableRegion=(\S+?),",i) if any(int(a)<=x<int(c) and int(b)<=y<int(d) for a,b,c,d in re.findall(r'\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]',r))][:6])
def size(): w,h=map(int,re.findall(r'(\d+)x(\d+)',sh('wm size'))[-1]); return w,h
def scroll(up=1): w,h=size(); sh(f'input swipe {w//2} {int(h*.7)} {w//2} {int(h*.32)} 400'); time.sleep(.8)
def scroll_to(rx,tries=9):
    """Until it's in view and clear of Android's own bar at the bottom, which would take the tap. The end of a list can't scroll further, so stop once nothing moves."""
    last=None
    for _ in range(tries):
        m=[(t,b) for t,b,_ in nodes() if t and re.search(rx,t)]; m=m[0] if m and m[0][1][3]-m[0][1][1]>8 else None
        if m and (mid(m[1])[1]<size()[1]-220 or m[1]==last): return m
        last=m and m[1]; scroll()
    return m
def back(): sh('input keyevent 4'); time.sleep(.8)
def mine(q):
    """What the app has saved. Read from a copy: opening a database that's in use, even just to look, can pull its latest changes out from under the program using it."""
    d=f'/data/data/{PKG}/databases/filebyfile.db'; c='/data/local/tmp/look.db'
    return sh(f'rm -f {c}*; for x in "" -wal; do cp {d}$x {c}$x 2>/dev/null; done; sqlite3 {c} "{q}"').strip()
def app():
    stop(); sh('am force-stop com.android.documentsui; am force-stop com.google.android.documentsui'); sh(f'am start -W -n {PKG}/com.kralnugames.filebyfile.MainActivity'); 
    if not wait('Your phone is',20) and wait("isn't responding",1): tap('^Wait$'); wait('Your phone is',30)   # some other app on a slow test phone, not ours: ours is checked in health
    time.sleep(.6)
def stop(): sh(f'am force-stop {PKG}'); time.sleep(.4)
exp=lambda: json.loads((WORK/'expected.json').read_text())
def cat(rel,f): 
    if rel.endswith(('.pdf','.txt')): return None # not visible without all-files access
    if rel.startswith('Download/'): return 'Downloads'
    if '/Screenshots/' in rel: return 'Screenshots'
    return {'mp4':'Videos','jpg':'Photos','mp3':'Audio'}.get(rel.rsplit('.',1)[-1])
def fsize(b):
    one=lambda v,u:(f'{round(v)}' if v>=99.95 else f'{v:.1f}'.removesuffix('.0'))+u
    return f'{b} bytes' if b<1000 else f'{int(b/1000+.5)} KB' if b<999500 else one(b/1e6,' MB') if b<999.95e6 else one(b/1e9,' GB')

def android(on):
    """Stops or starts all of Android except the bare system, and waits until storage is really back."""
    if not on: sh('stop'); time.sleep(4); return
    sh('setprop sys.boot_completed 0; start'); time.sleep(8)
    for _ in range(60):
        try:
            if sh('getprop sys.boot_completed',10).strip()=='1' and storage(): break
        except subprocess.TimeoutExpired: pass
        time.sleep(3)
    time.sleep(6); sh('input keyevent 82; wm dismiss-keyguard; input keyevent 3')
def storage(): return sh('touch /sdcard/ready && rm /sdcard/ready && echo yes',20).strip()=='yes'
def setup(again=2):
    if 'ranchu' not in sh('getprop ro.hardware') and 'goldfish' not in sh('getprop ro.hardware'): raise SystemExit('Not an emulator. Stopping.')
    adb('root'); time.sleep(3); adb('wait-for-device'); stop(); adb('uninstall',PKG)
    sh('settings put global hide_error_dialogs 1; svc power stayon true; input keyevent 82; wm dismiss-keyguard; settings put system screen_off_timeout 1800000')
    for _ in range(40):
        if storage(): break
        time.sleep(3)
    if not (WORK/'expected.json').exists(): subprocess.run([sys.executable,str(HERE/'make_files.py'),str(WORK)],check=True)
    sh('rm -rf /sdcard/DCIM/* /sdcard/Pictures/* /sdcard/Download/* /sdcard/Documents/* /sdcard/Movies/* /sdcard/Music/*')
    behind=lambda: time.time()-int(sh('date +%s').strip() or 0)
    # Android keeps its record of a file that comes back under the same name, old date and all, so let it notice they've gone first
    try: sh('content call --uri content://media --method scan_volume --arg external_primary',60)
    except subprocess.TimeoutExpired: pass
    sh('settings put global auto_time 0; cmd time_detector set_auto_detection_enabled false')
    for _ in range(6): # something may still put the clock right, so only go on once it has stayed back
        sh(f'date @{int(time.time())-300*86400}'); time.sleep(4)
        if behind()>200*86400: break
    print(f'     clock is {behind()/86400:.0f} days behind before copying')
    for d in ('DCIM','Pictures','Download','Documents','Movies','Music'): adb('push',str(WORK/d),'/sdcard/')
    n=pdfs=0
    for _ in range(6): # a freshly started phone may not have its media service up yet
        try: sh('content call --uri content://media --method scan_volume --arg external_primary',60); n=listed('media_type in (1,2,3) and _size>0'); pdfs=listed("_data like '%/Bills/bill%'")
        except (subprocess.TimeoutExpired,ValueError): pass
        if n>=80 and pdfs>=5: break
        if _==2: print('     storage never came up, so restarting Android'); android(False); android(True)
        time.sleep(8)
    print(f'     clock was {behind()/86400:.0f} days behind after copying, now put right:',sh(f'date @{int(time.time())}').strip())
    new=lambda: sum(listed(f"{w} and date_added>{int(time.time())-40*86400}") for w in ('media_type in (1,2,3) and _size>0',"_data like '%/Bills/bill%'"))
    k=new()
    if k and again: print(f'     Android gave {k} files today as their date, so copying them again'); return setup(again-1)
    ok(k==0,f'every test file looks old enough: {k} do not')
    ok(n>=80 and pdfs>=5,f'Android has listed the test files: {n}, and {pdfs} PDFs'); favourites()
    ok('Success' in adb('install','-r',APK),f'installs on API {API}')
def listed(where): return sh(f'content query --uri content://media/external/file --projection _id --where "{where}" 2>&1',60).count('Row:')
def favourites():
    """Set through Android. Nothing here edits Android's own database: that leaves its media service working from different data than what's on the disk."""
    print(sh("for n in 1 2 3 4 5 6; do content update --uri content://media/external/images/media --bind is_favorite:i:1 --where \"_display_name like 'IMG_fav%'\" 2>&1 && break; sleep 3; done").strip()[:300]); n=listed('is_favorite=1'); ok(n==3,f'three gallery favourites set: {n}')

def deny():
    app(); shot('first-open'); ok(wait("Let's see what's on the floor") is not None,'opens with no permissions and asks for nothing up front')
    tap('Choose what it can see'); shot('what-it-can-see'); tap('^Allow$'); time.sleep(1); shot('android-asks'); tap("(?i)^(don.t allow|deny)$"); time.sleep(1)
    ok(bool(wait("Can't see any")),'refused: says plainly it can see nothing, and does not ask again'); back(); ok(bool(wait('Your phone is')),'home still works after refusing')
    tap('^Space$'); x=texts(); ok('Not visible to File by File' in x and '100.0%' in x,'space page counts everything as not visible'); back()
def allow():
    app(); tap('Choose what it can see'); tap('^Allow$'); tap('(?i)^(allow|allow all)$'); time.sleep(2)
    if API>=33: # audio is its own question
        scroll_to('^Allow$'); tap('^Allow$'); tap('(?i)^(allow|allow all)$'); time.sleep(1)
    ok(len([t for t in texts() if t=='Can see all'])>=(1 if API<33 else 2) or not [t for t in texts() if t=='Allow'],'everything it asked for is granted')
    back(); wait('Quick Tidy'); t=time.time(); time.sleep(1); shot('home')
    done=wait('Checking for|Looking (around|for)|Resting',180,gone=True); ok(bool(done),f'scan and checks finished in about {time.time()-t:.0f}s'); shot('home-scanned')
def partial():
    """Android 14 and up can share just a few photos. The app must say so and count only those."""
    app(); tap('Choose what it can see'); tap('^Allow$'); shot('partial-question'); tap('(?i)^(allow limited access|select photos and videos)$'); time.sleep(4); shot('partial-picker')
    m=wait('(?i)^photo taken',20)
    if not m: ok(False,f'photo picker shows photos: {texts()[:20]}'); return
    xy(mid(m[1])); tap(r'(?i)^(allow|add|done)( \(?1\)?.*)?$'); time.sleep(3); shot('partial-chosen'); ok(bool(wait('only the ones you picked')),'says it can see only the picked ones'); back(); time.sleep(2)
    n=mine('select count(*) from file'); ok(n=='1',f'lists the one shared photo and nothing else: {n}'); tap('^Space$'); time.sleep(1); x=texts(); i=x.index('Photos') if 'Photos' in x else None; ok(i is not None and x[i+2].endswith('1 file'),'space page counts that one photo only'); shot('partial-space'); back()
def dashboard():
    """Every number on the space page against the files that were really made."""
    e=exp(); want={}
    for r,f in e['files'].items():
        c=cat(r,f)
        if c: want.setdefault(c,[0,0]); want[c][0]+=f['size']; want[c][1]+=1
    app(); tap('^Space$'); time.sleep(1); shot('space'); seen={}; tenths={}
    for _ in range(7):
        x=texts()
        for i,t in enumerate(x):
            if t in ('Photos','Videos','Screenshots','Downloads','Documents','Audio','Other visible files','Not visible to File by File') and i+2<len(x): seen[t]=x[i+2]; tenths[t]=x[i+1]
        if len(seen)>=8: break
        scroll()
    for c,(s,n) in want.items(): ok(seen.get(c)==f"{fsize(s)} · {n} file{'' if n==1 else 's'}",f'{c}: made {fsize(s)} in {n}, app says {seen.get(c)}')
    vals=[float(v.strip('%')) if 'under' not in v else 0.0 for v in tenths.values()]; ok(len(vals)==8 and abs(sum(vals)-100)<.35,f'percentages add up to {sum(vals):.1f} ({sum("under" in v for v in tenths.values())} shown as under 0.1%)'); shot('space-categories'); back()
def buckets():
    e=exp(); app(); tap('^Buckets$'); time.sleep(1); shot('buckets'); got={}
    for _ in range(5):
        x=texts()
        for i,t in enumerate(x[:-1]): got.setdefault(t,x[i+1])
        scroll()
    def n(title): m=re.match(r'([\d,]+) file',got.get(title,'')); return int(m[1].replace(',','')) if m else 0
    ok(n('Exact duplicates')==e['duplicate_extras'],f"exact duplicates: made {e['duplicate_extras']} spare copies, found {n('Exact duplicates')}")
    ok(n('Photos that look similar')==9,f"lookalikes: made 9 in 3 groups, found {n('Photos that look similar')}")
    s=e['screenshots']; ok([n('Screenshots older than a year'),n('Screenshots, 6 to 12 months old'),n('Screenshots from the last 6 months')]==[s['year'],s['mid'],s['new']],f"screenshots by age {s}")
    ok(got.get('Videos over 500 MB','').startswith('1 file · 620 MB'),'one boulder, 620 MB'); ok(got.get('Videos, 100 to 500 MB','').startswith('1 file · 140 MB'),'one big video, 140 MB')
    ok(n('Photos that might be blurry')==e['blurry'],f"blurry: made {e['blurry']}, found {n('Photos that might be blurry')}"); ok(n('Empty and tiny files')==1,'one empty file'); back()
def trashed(): return sorted(re.sub(r'.*/\.trashed-\d+-','',l) for l in sh("find /data/media/0 -name '.trashed-*'").splitlines() if '.trashed-' in l)
def duplicates():
    """Bin the spare copies, say no to Android, then yes, and look at what really happened."""
    e=exp(); app(); tap('^Buckets$'); 
    if not wait('^Exact duplicates$',4): scroll_to('^Exact duplicates$')
    tap('^Exact duplicates$'); time.sleep(2); x=texts(); ok('Keeping the camera original.' in x,'explains the copy it keeps'); shot('duplicates-bucket')
    print('     files with a recent date now:',listed(f'media_type in (1,2,3) and date_added>{int(time.time())-40*86400}'))
    tap('^Bin$'); shot('duplicates-confirm'); tap('^Yes, bin 8$'); time.sleep(1); ok(not trashed(),'binning moves nothing by itself'); back(); back()
    tap('^Bin pile waiting'); time.sleep(1.5); shot('bin-review'); ok(bool(wait('8 files')),'review lists 8 files'); tap('^Move 8 files to trash$'); wait("(?i)^(deny|don.t allow|cancel)$",40); shot('android-confirms'); tap("(?i)^(deny|don.t allow|cancel)$")
    ok(bool(wait('You said no',40)) and not trashed(),'said no to Android: nothing moved'); shot('said-no'); tap('still waiting'); tap('^Move 8 files to trash$'); tap('(?i)^(allow|move to trash)$',40)
    ok(bool(wait('8 files moved to trash',40)),'app reports 8 moved'); shot('moved'); t=trashed(); cam=sh('ls -a /data/media/0/DCIM/Camera').split(); made=[r.split('/')[-1] for r in e['files'] if r.startswith('DCIM/Camera/')]
    ok(len(t)==8 and all('dup' in r for r in t),f'the disk agrees: {len(t)} in the trash'); ok(not [n for n in made if n not in cam],f'all {len(made)} camera files still there, none of them trashed')
def restore():
    app(); tap('^More$'); tap('^In the trash$'); time.sleep(1.5); shot('in-the-trash'); ok(bool(wait('^8 files, ',10)),'after being shut and opened again, the trash page still has all 8')
    for left in (7,6,5):
        m=[(t,b) for t,b,_ in nodes() if t and '_dup' in t]; ok(len(m)>0,'the trash page lists them')
        if not m: return
        xy(mid(m[0][1])); tap('^Put 1 back$'); tap('(?i)^(allow|restore|move out of trash)$',40); got=wait('put back',30); ok(bool(got),'one file put back'+('' if got else f': {texts()[:14]}')); n=len(trashed()); ok(n==left,f'the disk agrees: {n} left in the trash')
        if n!=left: print('     ticked:',m[0][0],'| on disk:',trashed(),'| app remembers:',mine('select name from trashed').split('\n'),'| app says:',[x for x in texts() if 'back' in x or 'confirm' in x])
        time.sleep(5.5) # until the message has gone, so the next one can't be mistaken for it
TILE=r'^(Photo|Video|Huge video|Screenshot|Audio|Document), |^Stack of|^Folder '
def tiles(): return [(t,b) for t,b,_ in nodes() if t and re.search(TILE,t)]
def pile(n): return mid(wait(f'^{n} pile')[1])
def pick(t):
    """The small tiles lie on top, so aim for one near the middle that nothing smaller overlaps."""
    def clear(i): x,y=mid(t[i][1]); return not any(j!=i and b[0]<=x<=b[2] and b[1]<=y<=b[3] for j,(_,b) in enumerate(t))
    c=[i for i in range(len(t)) if clear(i)]; return t[c[len(c)//2]]
def meter(): return int(re.search(r'(\d+)%',wait('^Floor tidy')[0])[1])
def decided(): return mine("select count(*) from decision where session=(select max(id) from session)")
def quick():
    app(); tap('Quick Tidy'); time.sleep(3); t=tiles(); shot('floor'); low=40 if not trashed() else 35; ok(low<=len(t)<=50,f'{len(t)} tiles on the floor'); ok(not any('IMG_fav' in a or 'IMG_new' in a for a,_ in t),'no favourites and nothing recent among them')
    a=pick([x for x in t if not x[0].startswith('Stack')]); xy(mid(a[1])); ok(bool(wait('^Look$',10)),'tap lifts '+a[0][:40]); shot('floor-picked'); xy(pile('Keep')); time.sleep(1.5); ok(len(tiles())==len(t)-1 and decided()=='1','tap, tap: kept')
    t=tiles(); a=pick([x for x in t if not x[0].startswith('Stack')]); p,q=mid(a[1]),pile('Bin'); sh(f'input swipe {p[0]} {p[1]} {q[0]} {q[1]} 900'); time.sleep(1.5); did=len(tiles())==len(t)-1 and decided()=='2'; ok(did,'dragged to the bin'+('' if did else f': from {p} to {q}, picked {a[0][:30]}, now {[x for x in texts() if not re.search(TILE,x)][:16]}')); ok('1 ·' in wait('^Bin pile,')[0],'bin counter: '+wait('^Bin pile,')[0]); shot('floor-binned')
    xy(mid(wait('^Undo$')[1])); time.sleep(1.5); ok(len(tiles())==len(t) and decided()=='1','undo brings it back')
    w,h=size(); b=wait('^Floor tidy')[1]; y=int(h*.47); before=int(decided()); sh(f'input swipe 110 {int(h*.21)} {w-110} {y} 900'); time.sleep(1.2); m=wait('picked up|^Look$',8); shot('floor-patch'); ok(bool(m),'patch: '+(m[0] if m else 'nothing')); 
    if m: xy(pile('Later')); time.sleep(2); ok(int(decided())>before,f'patch to Later: {int(decided())-before} files')
def resume():
    a=sorted(t for t,_ in tiles()); m=meter(); sh('input keyevent 3'); time.sleep(1.5); stop(); app(); r=wait('Carry on Quick Tidy'); ok(bool(r),'after being shut down, home offers: '+(r[0] if r else '')); tap('Carry on Quick Tidy'); time.sleep(3)
    pos=tiles(); ok(sorted(t for t,_ in pos)==a and meter()==m,f'floor is exactly as it was: {len(a)} tiles, {m}%')
def stack():
    s=[x for x in tiles() if x[0].startswith('Stack')]
    if not s: print('     (no stacks left on this floor)'); return
    x,y=mid(s[0][1]); xy((x,y)); tap('^Look$'); time.sleep(1); shot('duplicate-stack'); ok(bool(wait('identical copies')),'stack fans out'); tap('^Close$')
def finish():
    tap('^Menu$'); shot('menu'); tap('^Finish'); time.sleep(3); shot('before-after'); ok(bool(wait('kept ·')),'end card: '+(wait('kept ·') or ['?'])[0]); m=wait('^The floor (before|after)'); a=m[0]; xy(mid(m[1])); b=wait('^The floor (before|after)')[0]; ok(a!=b,f'tap flips "{a}" to "{b}"'); shot('before-after-2'); scroll(); tap('^Home$')
def big():
    app(); tap('^Big Mess$'); shot('big-mess'); tap('^Start$'); time.sleep(3.5); t=tiles(); shot('big-floor'); ok(len(t)>0,f'wave one: {len(t)} tiles'); ok(mine('select count(distinct ids) from tile')==mine('select count(*) from tile'),'every file is on the list once: '+mine('select wave,count(*) from tile group by wave').replace('\n',' '))
    a=pick(t); xy(mid(a[1])); xy(pile('Keep')); time.sleep(1.5); m=meter(); stop(); app(); r=wait('Carry on Big Mess'); ok(bool(r),'shut down mid-wave: '+(r[0] if r else '')); tap('Carry on Big Mess'); time.sleep(2.5); ok(meter()==m and a[0] not in [x for x,_ in tiles()],'carries on in the same place')
    # clear the wave with patches until the next one is announced
    w,h=size()
    for i in range(14):
        sh(f'input swipe 110 {int(h*.21)} {w-90} {int(h*.80)} 700'); time.sleep(.8)
        if wait('picked up|^Look$',4): xy(pile('Keep')); time.sleep(1.6)
        if wait('^Keep going$',2): break
    n=wait('^Now: '); ok(bool(n),'next wave: '+(n[0] if n else '?')); shot('next-wave'); tap('^Keep going$'); time.sleep(2); shot('second-wave'); tap('^Menu$'); tap('^Finish'); time.sleep(2); scroll(); tap('^Home$')
def protect():
    app(); tap('^Buckets$'); scroll_to('^Videos over 500 MB$'); tap('^Videos over 500 MB$'); m=wait('holiday_boulder'); sh(f'input swipe {mid(m[1])[0]} {mid(m[1])[1]-150} {mid(m[1])[0]} {mid(m[1])[1]-150} 900'); time.sleep(1); shot('file-info'); tap('^Protect$'); time.sleep(1.5); back(); x=texts(); i=next((i for i,t in enumerate(x) if t=='Videos over 500 MB'),None)
    for _ in range(9): # it has gone to the bottom of the list, and the line under it matters
        if i is not None and i+1<len(x): break
        scroll(); x=texts(); i=next((i for i,t in enumerate(x) if t=='Videos over 500 MB'),None)
    ok(i is not None and i+1<len(x) and 'boulders' in x[i+1],f'protected video has left its bucket: {x[i+1:i+2] if i is not None else x}')
def hold(p): sh(f'input swipe {p[0]} {p[1]} {p[0]} {p[1]} 900'); time.sleep(1.2)
def last(rx): # the preview lies over the page it came from, which may have a button of the same name
    m=[(t,b) for t,b,_ in nodes() if t and re.search(rx,t)]; return m[-1] if m else None
def ltap(rx):
    m=last(rx)
    if not m: ok(False,f'could not find "{rx}" in {texts()[:30]}'); raise SystemExit(1)
    xy(mid(m[1])); time.sleep(.8)
def look(): import io; import numpy as np; from PIL import Image; return np.asarray(Image.open(io.BytesIO(adb('exec-out','screencap','-p',raw=True))).convert('RGB')).astype(int)
def middle(a): h,w=a.shape[:2]; return a[int(h*.3):int(h*.65),int(w*.1):int(w*.9)]
def secs(rx): m=last(rx); return sum(int(v)*60**i for i,v in enumerate(reversed(re.findall(r'\d+',m[0])))) if m else None
def viewer():
    """The full-screen preview, with files that really open."""
    sh(f'appops set {PKG} MANAGE_EXTERNAL_STORAGE allow')
    try: preview()
    finally: sh(f'appops set {PKG} MANAGE_EXTERNAL_STORAGE default'); app(); wait('Checking for|Looking (around|for)',60,gone=True)
def preview():
    app(); wait('Checking for|Looking (around|for)',90,gone=True)
    def bucket(): app(); tap('^Buckets$'); scroll_to('^Old downloads$'); tap('^Old downloads$'); time.sleep(1.5)
    def open_(n): m=scroll_to('^'+re.escape(n)+'$'); ok(bool(m),f'{n} is in the bucket'); hold((mid(m[1])[0],m[1][1]-45)); return bool(m)
    w,h=size(); bucket()
    if open_('wide_view.jpg'):
        t=time.time(); time.sleep(1.5); m=last(r'^\d+ of \d+$'); shot('viewer-photo'); a=look(); ok(bool(m) and bool(last('^wide_view.jpg$')),f'photo fills the screen, with its place: {m and m[0]}'); ok(middle(a).std()>20,'and the picture is really there')
        for gap in (.12,.18,.08,.25,.15): # started side by side, because on Android 11 each tap takes too long to get going
            sh(f'(input tap {w//2} {h//2} &) ; sleep {gap}; input tap {w//2} {h//2}'); time.sleep(1.2); b=look(); z=abs(middle(a)-middle(b)).mean()
            if z>8 and last(r'^\d+ of \d+$'): break
            print(f'     double tap not taken as one: changed by {z:.0f}'); back(); open_('wide_view.jpg'); time.sleep(1.5); a=look()
        ok(z>8 and bool(last(r'^\d+ of \d+$')),f'double tap zooms in (picture changed by {z:.0f})'); shot('viewer-zoomed'); sh(f'input swipe {w//2} {h//2} {w//4} {h//2-200} 500'); time.sleep(.8); c=look(); n=last(r'^\d+ of \d+$'); v=abs(middle(b)-middle(c)).mean(); ok(v>4 and n and n[0]==m[0],f'dragging while zoomed moves the picture (changed by {v:.0f}), not to the next file: {n and n[0]}'); back()
        ok(bool(wait('^Old downloads$',5)) and not last(r'^\d+ of \d+$'),'Back goes to the bucket'); open_('wide_view.jpg'); m=last(r'^\d+ of \d+$'); sh(f'input swipe {int(w*.8)} {h//2} {int(w*.2)} {h//2} 250'); time.sleep(1.5); n=last(r'^\d+ of \d+$'); at=lambda x:int(x[0].split()[0]); ok(n and at(n)==at(m)+1 or at(m)==int(m[0].split()[2]),f'swipe: from {m[0]} to {n and n[0]}')
        sh(f'input swipe {int(w*.2)} {h//2} {int(w*.8)} {h//2} 250'); time.sleep(1.5); ltap('^Turn sideways$'); time.sleep(2.5); shot('viewer-sideways'); d=look(); ok(d.shape[1]>d.shape[0],'turns sideways'); back(); time.sleep(2); ok(look().shape[0]>look().shape[1] and bool(wait('^Old downloads$',5)),'and is upright again afterwards')
        open_('wide_view.jpg'); ltap('^Info$'); shot('viewer-info'); ok(bool(wait('4000 × 3000',5)),'Info has the details'); back(); time.sleep(.5); ok(bool(last(r'^\d+ of \d+$')),'Back closes Info first'); back()
    if open_('clip.mp4'):
        time.sleep(2); p=wait('^Play$'); shot('viewer-video'); a=look(); ok(middle(a).std()>30,'video shows its first frame'); time.sleep(2); ok(secs(r'^\d+:\d\d$')==0 and bool(last('^Play$')),'and waits: nothing plays by itself'); ok(secs(r'^-\d+:\d\d$')==12,f"time left: {last(r'^-')}")
        xy(mid(p[1])); time.sleep(3); xy(mid(p[1])); time.sleep(1); s=secs(r'^\d+:\d\d$'); ok(bool(last('^Play$')) and s and 1<=s<=9,f'plays and pauses: at {s}s'); shot('viewer-video-paused'); ok(abs(middle(a)-middle(look())).mean()>1,'the picture has moved on')
        q=last('^Place in the recording$')[1]; xy((int(q[0]+(q[2]-q[0])*.75),mid(q)[1])); time.sleep(1.5); s=secs(r'^\d+:\d\d$'); ok(s in (8,9),f'jumps to three quarters: {s}s'); back()
    if open_('guide.pdf'):
        ok(bool(wait('^Page 1 of 3$',10)),'PDF opens'); time.sleep(1); shot('viewer-pdf'); a=look(); ltap('^Next page$'); time.sleep(1.2); ok(bool(wait('^Page 2 of 3$',5)) and abs(middle(a)-middle(look())).mean()>.3,'and turns the page'); back()
    if open_('notes.txt'): ok(bool(wait('Shopping for the test party',10)),'text file can be read'); shot('viewer-text'); back()
    bucket()
    if open_('notes.txt'): k=mine("select count(*) from decision"); ltap('^Keep$'); ok(bool(wait('^Kept|kept',6)) and int(mine('select count(*) from decision'))==int(k)+1,'Keep from the preview, and back in the bucket')
    bucket()
    if open_('guide.pdf'):
        ltap('^Bin$'); ok(bool(wait('go to trash first',5)),'Bin from the preview asks the same question as before'); tap('^Yes, bin 1$'); time.sleep(1); ok('guide.pdf' in sh('ls /sdcard/Download'),'and moves nothing')
        app(); tap('^Bin pile waiting'); time.sleep(1.5); m=wait('^guide.pdf$'); hold((mid(m[1])[0],m[1][1]-45)); wait('^Page 1 of 3$',10); ltap('^Protect$'); time.sleep(1); ok(bool(wait("The bin's empty",8)) and 'guide.pdf' in sh('ls /sdcard/Download'),'protecting a binned file takes it out of the bin')
    bucket()
    if open_('meme_0.jpg'):
        ltap('^Bin$'); tap('^Yes, bin 1$'); time.sleep(1); fav=lambda v: sh(f"content update --uri content://media/external/images/media --bind is_favorite:i:{v} --where \"_display_name='meme_0.jpg'\""); fav(1); app(); wait('Checking for|Looking (around|for)',60,gone=True); tap('^Bin pile waiting'); time.sleep(1); ok(bool(wait('unprotect 1 protected file',8)),'made a favourite while in the bin: the bin says it is blocked'); shot('protected-blocks')
        m=wait('^Move .* to trash'); ok(m is not True and m is not None,'the move button is there'); xy(mid(m[1])); time.sleep(2); ok(not wait('(?i)^(allow|move to trash)$',2) and 'meme_0.jpg' in sh('ls /sdcard/Download') and not [x for x in trashed() if 'meme' in x],'and pressing it does nothing'); back(); tap('^Bin pile waiting'); tap('^Take out$'); time.sleep(1); fav(0)
    app(); tap('Quick Tidy'); time.sleep(3); t=tiles(); d=int(decided()); a=pick([x for x in t if not x[0].startswith('Stack')]); hold(mid(a[1])); m=last(r'^\d+ of \d+$'); shot('viewer-floor'); ok(bool(m),f'from the floor: {m and m[0]}'); back(); time.sleep(1); ok(sorted(x for x,_ in tiles())==sorted(x for x,_ in t),'Back: the floor is exactly as it was'); hold(mid(a[1])); ltap('^Later$'); time.sleep(1.5); ok(len(tiles())==len(t)-1 and int(decided())==d+1,'Later from the preview, back on the floor')
def folder():
    """Share one folder by hand. It also holds a photo the gallery already knows, which must still count once."""
    app(); tap('^Settings$'); scroll_to('What File by File can see'); tap('What File by File can see'); scroll_to('^Pick a folder$'); tap('^Pick a folder$'); time.sleep(3); shot('android-picker')
    if not wait('^Documents$',5): tap('(?i)^show roots$'); time.sleep(1)
    m=wait('^Documents$'); w,h=size()
    if m[1][3]>h*.72: scroll()   # the picker's own bottom bar covers it
    tap('^Documents$'); time.sleep(1); tap('^Bills$'); time.sleep(1)
    if API==33: xy((w//2,h-190)) # the picker's bottom button, which Android 13's tool can't measure
    else: tap('(?i)^use this folder$')
    tap('(?i)^allow$'); time.sleep(4); wait('Documents/Bills'); shot('folder-shared'); sh('input keyevent 4'); time.sleep(1); back(); wait('Checking for|Looking (around|for)',60,gone=True)
    rows=mine("select source,count(*) from file where folder='Documents/Bills' group by source"); ok(rows=='0|1\n1|5'.replace('\\n','\n'),'Bills: 5 documents, and the photo inside it counted once: '+rows.replace('\n',' '))
    tap('^Buckets$'); scroll_to('^Old documents$'); tap('^Old documents$'); time.sleep(1.5); m=wait('^bill_3.pdf$'); xy(mid(m[1])); shot('documents'); tap('^Bin$'); shot('documents-warning'); ok(bool(wait('no trash')),'warns that this folder has no trash'); tap('^Yes, bin 1$'); time.sleep(1); back(); back()
    tap('^Bin pile waiting'); tap('^Delete 1 for good'); time.sleep(1); shot('delete-for-good'); there=lambda: 'bill_3.pdf' in sh('ls /sdcard/Documents/Bills'); tap('^Delete 1 for good$'); time.sleep(1.5); ok(there(),'the delete button does nothing until the box is ticked'); tap("^I understand"); tap('^Delete 1 for good$'); ok(bool(wait('deleted for good$',30)),'app reports it deleted'); shot('deleted'); ok(not there() and 'bill_2.pdf' in sh('ls /sdcard/Documents/Bills'),'that one file is gone and its neighbours are not')
def crowd():
    """Six thousand more photos: how long does everything take, and does the floor stay smooth?"""
    import io,tarfile,random; from PIL import Image
    stop(); b=io.BytesIO(); Image.effect_noise((320,240),60).convert('RGB').save(b,'JPEG'); base=b.getvalue(); tar=SHOTS/'crowd.tar'; n=6000; r=random.Random(3)
    with tarfile.open(tar,'w') as t:
        for i in range(n):
            d=base+bytes([i%251,i//251])*(1+(i//2)%900 if i<1200 else i); f=tarfile.TarInfo(f'Crowd/C{i:05}.jpg'); f.size=len(d); f.mtime=time.time()-86400*(40+i%900); t.addfile(f,io.BytesIO(d))
    adb('push',str(tar),'/data/local/tmp/crowd.tar'); tar.unlink(); sh('cd /sdcard/DCIM && tar xf /data/local/tmp/crowd.tar; rm /data/local/tmp/crowd.tar; content call --uri content://media --method scan_volume --arg external_primary'); 
    names=listed("_data like '%/Crowd/C%'"); app(); t=time.time(); wait('Checking for|Looking (around|for)',8); shot('crowd-scanning')
    got=0
    while time.time()-t<150 and got<6000: got=int(mine("select count(*) from file where folder='DCIM/Crowd'") or 0); time.sleep(.3)
    ok(got==6000,f'{got} of {names} crowd files listed {time.time()-t:.1f}s after opening'); looked=lambda: int(mine('select count(*) from analysis where looked=1') or 0); left=looked(); a=time.time()
    while looked()<=left and time.time()-a<90: time.sleep(.5)
    print(f'     duplicate check of 1200 same-size candidates: {time.time()-a:.0f}s'); left=looked(); a=time.time(); time.sleep(12); print(f'     lookalike check: {(looked()-left)/(time.time()-a):.0f} photos a second on this emulator')
    wait('Checking for|Looking (around|for)',150,gone=True); 
    stop(); sh('logcat -c'); app(); x=[any('Looking around' in t for t in texts()) for _ in range(3)]; ok(not any(x),f'opening it again with nothing changed does not list everything again: {x}'); measure('v0.5.0, new')
    was=os.environ.get('FBF_LAST')
    if not was: return
    # The same phone, the same files: the last version as Kris had it, then this one put on over the top.
    stop(); adb('uninstall',PKG); ok('Success' in adb('install',was),'the last version installs'); allow(); wait('Checking for|Looking (around|for)',170,gone=True); measure('v0.4.0, as it was sent out')
    d=lambda: mine('select count(*),sum(pile) from decision'); k=d(); stop(); ok('Success' in adb('install','-r',str(pathlib.Path(was).with_name('debug.apk'))),'this version goes on over the last one'); app(); ok(d()==k and bool(wait('Carry on Big Mess',10)),f'every choice still there: {k}'); wait('Checking for|Looking (around|for)',90,gone=True); measure('v0.5.0, but still a debug build')
    stop(); adb('install','-r',APK); app(); wait('Checking for|Looking (around|for)',90,gone=True); measure('v0.5.0, as it is sent out')
def old_game(where,small,pics,days=500):
    """A made-up old game: thousands of tiny files, which all arrived today. The pictures are ones Android's gallery knows about, the rest only all-files access shows."""
    import io,tarfile; from PIL import Image
    b=io.BytesIO(); Image.new('RGB',(24,24),(90,60,160)).save(b,'PNG'); png=b.getvalue(); tar=SHOTS/'game.tar'; top=where.split('/')[-1]
    with tarfile.open(tar,'w') as t:
        for i in range(small+pics):
            pic=i>=small; d=(png if pic else b'made up ')+f'{i:06}'.encode()*(20+i%60); f=tarfile.TarInfo(f'{top}/'+(f'Pictures/p{i:05}.png' if pic else f'Data/part{i%9}/m{i:05}.rxdata')); f.size=len(d); f.mtime=time.time()-86400*(days+i%300); t.addfile(f,io.BytesIO(d))
    adb('push',str(tar),'/data/local/tmp/game.tar'); tar.unlink(); sh(f'cd "/sdcard/{where.rsplit("/",1)[0]}" && tar xf /data/local/tmp/game.tar; rm /data/local/tmp/game.tar',900); sh('content call --uri content://media --method scan_volume --arg external_primary',900)
    n=0; end=time.time()+240
    while n<small+pics and time.time()<end: n=on_disk(where); time.sleep(1)
    ok(n==small+pics,f'{n:,} made-up files are on the disk')
def on_disk(where): return int(sh(f'find "/data/media/0/{where}" -type f ! -name ".trashed-*" | wc -l').strip() or 0)
def in_trash(where): return int(sh(f'find "/data/media/0/{where}" -type f -name ".trashed-*" | wc -l').strip() or 0)
def all_files(): sh(f'appops set {PKG} MANAGE_EXTERNAL_STORAGE allow')
def quiet(secs=170): wait('Checking for|Looking (around|for)',secs,gone=True)
def num(rx,secs=30):
    m=wait(rx,secs); return int(re.search(r'[\d,]+',m[0])[0].replace(',','')) if m else None
def memory(): return int((re.search(r'TOTAL PSS:\s+(\d+)',sh(f'dumpsys meminfo {PKG}')) or [0,0])[1])//1000
def pick_folder(rx,still=True):
    app(); still and quiet(); tap('^Clean a folder'); ok(bool(wait('^Full of small files$',40)),'the folder page points out the folder full of small files'); shot('folders'); tap(rx); time.sleep(1)
def crate(): return next(((t,b) for t,b in tiles() if t.startswith('Folder ')),None)
def aim():
    """Clean chosen folders whatever their age, with a folder of small files as one crate and a favourite inside it."""
    old_game('Download/Old Game',800,150); sh('mkdir -p "/sdcard/Documents/Old Notes"; for i in 1 2 3 4 5; do head -c 200$i /dev/urandom > "/sdcard/Documents/Old Notes/n$i.pdf"; done; content call --uri content://media --method scan_volume --arg external_primary'); time.sleep(3); all_files(); G='Download/Old Game'
    print(sh("content update --uri content://media/external/images/media --bind is_favorite:i:1 --where \"_display_name='p00800.png'\" 2>&1").strip()[:200]); ok(listed('is_favorite=1')==4,'one picture in the old game is a favourite')
    names=lambda: sh(f'cd "/data/media/0/{G}" && find . -type f ! -name ".trashed-*" -exec md5sum {{}} + | sort -k2'); before=names()
    pick_folder('^Old Game$'); x=' | '.join(texts()); ok('950 files' in x and '1 protected file, staying put' in x,'count, size and the protected file are shown'); tap('^Files$'); time.sleep(.8); tap('^Name$'); time.sleep(.8); shot('folders-one-ticked')
    m=scroll_to('^Documents$'); ok(bool(m),'other folders are listed'); xy(mid(m[1])); m=wait('^2 folders ·',8); ok(bool(m),'two folders picked: '+(m[0] if m else str(texts()[-8:]))); shot('folders-two-ticked'); tap('^Tidy these$'); time.sleep(3)
    m=wait('^Cleaning: ',20); ok(bool(m) and 'and 1 more' in m[0],'the banner says what is being cleaned: '+(m[0] if m else '?')); shot('folder-floor'); c=crate(); ok(bool(c) and '949 files' in c[0],'files that arrived today are in it, as one crate: '+(c[0] if c else str(texts()[:12])))
    if not c: where(); return
    ok(int(mine('select count(*) from tile where folder is not null and session=(select max(id) from session)'))==1,'one tile for the whole folder')
    xy(mid(c[1])); xy(pile('Bin')); time.sleep(1.5); ok(decided()=='0' and bool(wait('^1 protected file in here',8)) and not wait('^Bin whole folder$',1),'a favourite inside stops the whole folder being binned, and it says which'); shot('crate-protected'); tap('^Close$')
    for p,want in (('Keep',1),('Later',3)): c=crate(); xy(mid(c[1])); xy(pile(p)); time.sleep(2); ok(decided()=='949' and not crate(),f'{p}: 949 files in one go'); tap('^Keep going$'); tap('^Undo$'); time.sleep(2); wait('^Keep going$',3) and tap('^Keep going$'); ok(decided()=='0' and bool(crate()),'and one undo brings it back')
    c=crate(); xy(mid(c[1])); tap('^Look$'); time.sleep(1); scroll_to('^Bin the other 949 files$'); tap('^Bin the other 949 files$'); time.sleep(2); ok(decided()=='949' and not trashed(),'bin the others: on the pile, nothing moved'); shot('crate-binned')
    app(); tap('^Bin pile waiting'); time.sleep(2); lines=[t for t in texts() if t=='Old Game']; shot('bin-folder-line'); ok(len(lines)>=1 and not [t for t in texts() if '.rxdata' in t and 'Biggest' not in t],'the review shows the folder as a line, not 949 files'); scroll_to('^Show all 800$'); tap('^Show all 800$'); time.sleep(1.5); scroll(); ok(bool(wait('rxdata',8)),'and every file when asked'); shot('bin-folder-open'); 
    tap('^Move 800 other files to trash'); time.sleep(1); tap("^I've checked them"); tap('^Move 800 to trash$'); time.sleep(1); shot('moving-800'); got=num('files moved to trash$',240); shot('moved-800'); ok(got==800 and in_trash(G)==800,f'app says {got}, the disk says {in_trash(G)}')
    tap('still waiting'); tap('^Move 149 files to trash$'); tap('(?i)^(allow|move to trash)$',40); got=num('files moved to trash$',90); ok(got==149 and in_trash(G)==949,f'and the pictures, through Android: {got}, {in_trash(G)} in the trash'); ok('p00800.png' in sh(f'ls "/sdcard/{G}/Pictures"'),'the favourite never moved')
    app(); tap('^More$'); tap('^In the trash$'); time.sleep(3); shot('trash-folder-line'); tap('^Tick all 949$'); time.sleep(1); tap('^Put 949 back$'); tap('(?i)^(allow|restore|move out of trash)$',60); got=num(r'^[\d,]+ files put back$',240); shot('put-back-949'); ok(got==949 and in_trash(G)==0 and names()==before,f'{got} put back, every one where it was with the same contents')
    # the lot again, opened this time
    pick_folder('^Old Game$'); tap('^Tidy this$'); time.sleep(3); c=crate(); xy(mid(c[1])); tap('^Look$'); time.sleep(1); scroll_to('^Open to sort inside$'); tap('^Open to sort inside$'); time.sleep(3); shot('crate-opened'); c=crate(); ok(len(tiles())>10 and bool(c) and c[0].startswith('Folder Data, 800 files'),f'opened: {len(tiles())} tiles on the floor, the pictures one by one and a smaller crate: {c and c[0]}'); n=mine('select count(*),sum(folder is not null) from tile where session=(select max(id) from session)'); ok(n=='150|1',f'149 pictures and one crate of 800, so all 949: {n}')
    sh(f'rm -rf "/sdcard/{G}" "/sdcard/Documents/Old Notes"; content call --uri content://media --method scan_volume --arg external_primary')
def flood():
    """Thirty thousand files to the trash: is the count honest, what if the app is shut halfway, how long and how much memory?"""
    G='Download/Big Old Game'; S,P=28000,2000; t=time.time(); old_game(G,S,P); all_files(); print(f'     making them took {time.time()-t:.0f}s'); app(); t=time.time(); got=0
    while got<S+P and time.time()-t<240: got=int(mine(f"select count(*) from file where folder like '{G}%'") or 0); time.sleep(1)
    ok(got==S+P,f'{got:,} listed {time.time()-t:.0f}s after opening'); print('     memory with everything listed:',memory(),'MB'); peak=[0]
    t=time.time(); pick_folder('^Big Old Game$',False); tap('^Tidy this$'); c=None
    while not c and time.time()-t<90: c=crate()
    ok(bool(c) and '30,000 files' in c[0],'one crate: '+(c[0] if c else str(texts()[:10]))); shot('flood-crate')
    if not c: where(); return
    xy(mid(c[1])); t=time.time(); xy(pile('Bin')); m=wait('30,000 files on the bin pile',30); ok(bool(m) and in_trash(G)==0,f'binned in one go, {time.time()-t:.1f}s, nothing moved yet'); t=time.time(); app(); ok(bool(wait('^Bin pile waiting',60)),f'shut and opened again: still on the pile, {time.time()-t:.0f}s'); tap('^Bin pile waiting'); t=time.time(); m=wait('^Move 28,000 other files to trash',60); took=time.time()-t; shot('flood-review'); ok(bool(m) and took<30,f'the review opens in {took:.1f}s'); ok(bool(scroll_to('^Show all 28,000$')),'with the folder on a line')
    def go(n): tap(f'^Move {n:,} other files to trash',40); time.sleep(1); tap("^I've checked them"); tap(f'^Move {n:,} to trash$'); return time.time()
    def watch(until,limit):
        """Reads the screen, then the disk. The app must never claim more than has really gone."""
        seen=[]; phases=[]; end=time.time()+limit; lies=0
        while time.time()<end:
            x=texts(); line=next((v for v in x if re.search(r'of [\d,]+ files (moved|checked|put back)$',v)),None); ph=next((v for v in x if v.endswith('…')),None)
            if ph and ph not in phases: phases.append(ph); shot('progress-'+re.sub(r'\W+','-',ph.lower()).strip('-'))
            if line and line.endswith('moved'):
                n=int(line.split()[0].replace(',','')); d=in_trash(G); seen.append((n,d)); lies+=n>d; peak[0]=max(peak[0],memory())
                if until and n>=until: break
            if any(re.search(r'files moved to trash$|^Where it got to$|^[\d,]+ files put back$',v) for v in x): break
            time.sleep(1.5)
        print('     phases:',phases,'| the app said / really in the trash:',seen[::max(1,len(seen)//12)]); return seen,lies
    t=go(S); seen,lies=watch(7000,500); rate=(seen[-1][0] if seen else 0)/(time.time()-t); shot('flood-moving'); ok(len(seen)>2 and not lies,f'the count goes up and is never ahead of the disk: {len(seen)} looks, {rate:.0f} files a second')
    sh(f'am force-stop {PKG}'); time.sleep(3); really=in_trash(G); t=time.time(); sh(f'am start -W -n {PKG}/com.kralnugames.filebyfile.MainActivity'); m=wait('^Where it got to$',120); shot('flood-cut-short'); ok(bool(m),f'shut halfway: the next opening says so, {time.time()-t:.0f}s')
    if m: a,b=num('files moved to trash$',5),num('files not moved$',5); ok(a==really and b==S-really,f'and accounts for every file: {a} moved, {b} not; the disk says {really} and {S-really}')
    app(); tap('^Bin pile waiting'); left=S-really; wait(r'^Move [\d,]+ other files',60); t=go(left); seen,lies=watch(None,1000); took=time.time()-t; m=num('files moved to trash$',30); shot('flood-report'); ok(m==left and in_trash(G)==S and not lies,f'the rest: app says {m}, disk {in_trash(G)-really}. {took:.0f}s, {left/took:.0f} files a second'); print('     the summary:',[x for x in texts() if 'trash' in x or 'took' in x][:4])
    tap('still waiting'); wait('^Move 2,000 files to trash$',60); tap('^Move 2,000 files to trash$'); t=time.time()
    for i in range(2): wait('(?i)^(allow|move to trash)$',90); shot(f'android-part-{i+1}'); tap('(?i)^(allow|move to trash)$',10); time.sleep(2)
    m=num('files moved to trash$',200); ok(m==P and in_trash(G)==S+P and on_disk(G)==0,f'2,000 pictures in two questions from Android, {time.time()-t:.0f}s: app says {m}. All {in_trash(G):,} are in the trash'); print(f'     most memory while moving: {peak[0]} MB')
    if time.time()-t0>1500: print('     no time left to put them back on this phone'); return
    app(); tap('^More$'); t=time.time(); tap('^In the trash$'); ok(bool(wait('^Tick all 30,000$',90)),f'the trash page lists them in {time.time()-t:.0f}s'); shot('flood-trash'); tap('^Tick all 30,000$'); time.sleep(2); tap('^Put 30,000 back$'); t=time.time(); end=t+800
    while time.time()<end and not wait(r'^[\d,]+ files put back$',1): 
        if wait('(?i)^(allow|restore|move out of trash)$',1): tap('(?i)^(allow|restore|move out of trash)$',5)
        time.sleep(2)
    m=num(r'^[\d,]+ files put back$',5); shot('flood-put-back'); ok(m==S+P and on_disk(G)==S+P and in_trash(G)==0,f'{m} put back in {time.time()-t:.0f}s; disk says {on_disk(G):,}')
def listed_():
    """The tidy buttons wait while files are being listed, so do the same, and say so if it was needed."""
    if wait('Looking around',1): t=time.time(); wait('Looking around',60,gone=True); print(f'     was listing files on opening, for {time.time()-t:.0f}s more')
def measure(name):
    """How long the app's own thread spends on each frame, and how long frames take altogether. This phone draws in software, so only compare one line with another."""
    got={}; w,h=size()
    def frames():
        head=None; o={}
        for l in sh(f'dumpsys gfxinfo {PKG} framestats').splitlines():
            c=l.strip().rstrip(',').split(',')
            if c[0]=='Flags': head=c
            elif head and len(c)>=len(head)-1 and c[0]=='0':
                try: r=dict(zip(head,map(int,c)))
                except ValueError: continue
                o[r['IntendedVsync']]=((r['SyncQueued']-r['HandleInputStart'])/1e6,(r['FrameCompleted']-r['IntendedVsync'])/1e6)
        return {k:v for k,v in o.items() if 0<=v[0]<5000 and 0<=v[1]<5000}
    def part(n,l): sh(f'dumpsys gfxinfo {PKG} reset'); f={}; [(x(),time.sleep(.7),f.update(frames())) for x in l]; got[n]=f
    def swipe(a,b,ms): sh(f'input swipe {a[0]} {a[1]} {b[0]} {b[1]} {ms}')
    def floor(n):
        t=tiles(); ok(0<len(t)<=54,f'{n}: {len(t)} tiles drawn of {mine("select count(*) from tile where session=(select max(session) from tile)")} in the newest tidy'); q=[pile(p) for p in ('Keep','Bin','Later')]; k=[mid(b) for _,b in random.Random(1).sample(t,min(6,len(t)))]; part(n+': drag',[lambda i=i,p=p: swipe(p,q[i%3],600) for i,p in enumerate(k)])
        part(n+': patch',[x for i in range(3) for x in (lambda i=i: swipe((90,int(h*(.22+.18*i))),(w-90,int(h*(.36+.18*i))),600),lambda i=i: xy(q[i%2*2]))])
    import random
    app(); listed_(); print('     home offers:',[t for t in texts() if 'Quick Tidy' in t or 'Big Mess' in t]); tap('Quick Tidy'); time.sleep(4)
    if not tiles(): # the last measuring cleared that floor and was shut on its end page, so that's where it carries on. Anything else is a fault.
        x=texts(); ok('All clear!' in x and mine("select count(*) from tile t join session s on s.id=t.session where s.mode=0 and s.ended is null and not exists (select 1 from decision d where instr(t.ids,d.id)>0)")=='0',f'an empty floor only because it was all tidied: {x[:6]}'); scroll(); tap('^Home$'); time.sleep(1); tap('^Quick Tidy$'); time.sleep(4)
    elif len(tiles())<30: # mostly tidied by the last measuring, so start a fresh one of the same size
        tap('^Menu$'); tap('^Finish'); time.sleep(3); scroll(); tap('^Home$'); time.sleep(1); tap('^Quick Tidy$'); time.sleep(4)
    shot('crowd-floor'); floor('Quick Tidy'); app(); listed_(); tap('Big Mess'); time.sleep(1)
    if last('^Start$'):
        for _ in range(5): # a tap while the sheet is still opening goes nowhere
            if any(x.get('checked')=='true' for _,_,x in nodes()): break
            ltap('^Include the last'); time.sleep(1.5)
        ok(any(x.get('checked')=='true' for _,_,x in nodes()),'new files are included'); shot('crowd-big-start'); ltap('^Start$') # the crowd arrived today, so without this Big Mess would leave it out
    time.sleep(5)
    for _ in range(12): # the first wave is only the few duplicates, so clear it to reach a full floor
        if len(tiles())>=20: break
        if last('^All clear!$'): break
        swipe((90,int(h*.21)),(w-90,int(h*.80)),700); time.sleep(1)
        if wait('picked up|^Look$',3): xy(pile('Keep')); time.sleep(1.6)
        if wait('^Keep going$',2): tap('^Keep going$'); time.sleep(2)
    if not tiles(): print('     no tiles; the screen says:',texts()[:20])
    k=int(mine('select count(*) from tile')); ok(k>6000,f'Big Mess holds {k} tiles'); shot('crowd-big'); floor('Big Mess'); app(); tap('^Buckets$'); scroll_to('^Screenshots older than a year$|^Exact duplicates$'); tap('^Exact duplicates$'); time.sleep(2); part('Scrolling a bucket',[lambda i=i: swipe((w//2,int(h*.75)),(w//2,int(h*.25)),200) for i in range(7)])
    print(f'  == {name}'); pc=lambda l,p: sorted(l)[min(len(l)-1,int(len(l)*p))]
    for n,f in got.items():
        if not f: print(f'     {n}: no frames recorded'); continue
        u=[a for a,_ in f.values()]; a=[b for _,b in f.values()]; print(f'     {n:20} {len(f):4} frames | app\'s own thread: middle {pc(u,.5):5.1f} ms, slowest tenth {pc(u,.9):5.1f}+, worst {max(u):5.0f}, over 16 ms {sum(x>16.7 for x in u)*100//len(u):3}% | whole frame: middle {pc(a,.5):5.0f}, slowest tenth {pc(a,.9):5.0f}+')
    print('     memory:',re.sub(r'\s+',' ',(re.search(r'TOTAL PSS:\s+\d+',sh(f'dumpsys meminfo {PKG}')) or ['?'])[0]),'KB')
def make_app(pkg,label):
    """A real, empty, installable app, signed with a key that is thrown away."""
    d=WORK.parent/'fbf-test-apps'; d.mkdir(exist_ok=True); sdk=pathlib.Path(os.environ.get('ANDROID_HOME') or os.environ['ANDROID_SDK_ROOT'])
    v=lambda p:[int(x) for x in re.findall(r'\d+',p.name)]; bt=max((p for p in (sdk/'build-tools').iterdir() if (p/'aapt2').exists()),key=v); jar=max((p for p in (sdk/'platforms').iterdir() if (p/'android.jar').exists()),key=v)/'android.jar'
    run=lambda *a: subprocess.run([str(x) for x in a],check=True,capture_output=True); key=d/'once.jks'; m=d/'AndroidManifest.xml'; out=d/f'{pkg}.apk'
    if not key.exists(): run('keytool','-genkeypair','-keystore',key,'-storepass','throwaway','-alias','once','-keyalg','RSA','-validity','2','-dname','CN=test')
    m.write_text(f'<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{pkg}"><application android:hasCode="false" android:label="{label}"><activity android:name=".Main" android:exported="true"><intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter></activity></application></manifest>')
    run(bt/'aapt2','link','-I',jar,'--manifest',m,'--min-sdk-version','30','--target-sdk-version','34','-o',out); run(bt/'apksigner','sign','--ks',key,'--ks-pass','pass:throwaway',out); r=adb('install','-r',str(out)); ok('Success' in r,f'installed the test app {label}')
def apps():
    """Uninstalling, using three empty apps made a moment ago. Nothing else on the phone may change."""
    mk={'com.example.sparegame':'Spare Game','com.example.oldtorch':'Old Torch','com.example.keepme':'Keep Me'}
    for p,l in mk.items(): make_app(p,l)
    have=lambda: set(sh('pm list packages').split()); start=have(); sh(f'appops set {PKG} GET_USAGE_STATS default')
    app(); tap('^Apps$'); ok(bool(wait('Spare Game')),'lists the apps that were installed'); x=' | '.join(texts()); shot('apps'); ok(all(l in x for l in mk.values()),'all three are there'); ok('3 apps you installed' in x,'and nothing else: '+x[:160])
    ok('Full sizes and last opened' in x and 'at least' in x,'says sizes are only partly known without usage access')
    def choose():
        tap('Spare Game'); tap('Old Torch'); tap('^Uninstall 2…$'); time.sleep(1); tap('^Uninstall 2$'); time.sleep(1.5); ok(have()==start and bool(wait('no trash for apps',4)),'the button does nothing until the box is ticked'); tap('^I understand'); shot('apps-warning'); tap('^Uninstall 2$'); time.sleep(2); shot('android-asks-uninstall')
    choose(); tap('(?i)^cancel$'); ok(bool(wait('^Nothing uninstalled$')),'said no to Android: told nothing went'); shot('apps-said-no'); ok(have()==start,'and nothing did'); tap('^OK$')
    choose()
    for i in range(2): tap('(?i)^(ok|uninstall)$',30); time.sleep(3)
    m=wait('^2 apps uninstalled$',30); ok(bool(m),'reports two uninstalled')
    if not m: print('     android said:\n'+'\n'.join(l[:220] for l in adb('logcat','-d').splitlines() if re.search(r'ninstall|ActivityTaskManager: (START|Displayed)|Activity.*(result|timeout)',l))[-5000:])
    shot('apps-done'); ok(start-have()=={'package:com.example.sparegame','package:com.example.oldtorch'},f'Android agrees, and nothing else changed: {start-have()}'); tap('^OK$')
    sh(f'appops set {PKG} GET_USAGE_STATS allow'); app(); tap('^Apps$'); wait('Keep Me'); time.sleep(1.5); x=' | '.join(texts()); shot('apps-usage-access'); ok('Full sizes and last opened' not in x and 'at least' not in x and 'of used space' in x,'full sizes with usage access: '+x[:200])
    tap('^Info$'); time.sleep(2); ok(bool(wait('Keep Me')) and not wait('^Your apps$',1),"Info opens Android's page for it"); shot('android-app-page'); back()
def unseen():
    """With usage access, a file the app can't see must still turn up in the totals, at about the right size."""
    sh(f'appops set {PKG} GET_USAGE_STATS allow'); names=('Apps you installed',"Other apps, mostly the phone's own","Files it can't see",'Android itself and the rest')
    def read():
        app(); tap('^Space$'); time.sleep(2); got={}
        for _ in range(9):
            x=texts()
            for i,t in enumerate(x):
                if t in names+('Not visible to File by File',) and i+2<len(x): v,u=x[i+2].split(' ')[:2]; got[t]=float(v)*{'bytes':1e-6,'KB':1e-3,'MB':1,'GB':1e3}[u]
            if len(got)==5: break
            scroll()
        return got
    a=read(); shot('unseen-before'); ok(len(a)==5,f'shows what the unseen part is made of: {a}'); whole=a.pop('Not visible to File by File',0); ok(abs(sum(a.values())-whole)<whole*.02+1,f'the parts add up: {sum(a.values()):.0f} of {whole:.0f} MB')
    sh('mkdir -p /sdcard/Download; dd if=/dev/urandom of=/sdcard/Download/plans.zip bs=1048576 count=400; sync',170); time.sleep(4); b=read(); shot('unseen-after'); d=b.get(names[2],0)-a.get(names[2],0)
    ok(380<d<460,f'a 419 MB zip it cannot see shows up as {d:.0f} MB more'); ok(mine("select count(*) from file where name='plans.zip'")=='0','without claiming to have seen the file itself'); sh('rm /sdcard/Download/plans.zip')
def everything():
    """All-files access, switched on by hand in Android's settings: a PDF can be binned, really goes to Android's trash, and comes back."""
    sh('mkdir -p /sdcard/Android/media/com.example.chat/Backups /sdcard/Download/.hidden'); put=lambda p,n: sh(f'dd if=/dev/urandom of="{p}" bs=1024 count={n}')
    put('/sdcard/Download/plans.zip',900); put('/sdcard/Android/media/com.example.chat/Backups/chat.db.crypt14',300); put('/sdcard/Android/media/com.example.chat/notes.pdf',200); put('/sdcard/Download/.hidden/secret.pdf',100)
    sh('sync; content call --uri content://media --method scan_volume --arg external_primary'); time.sleep(3)
    app(); ok(mine('select count(*) from file where source=2')=='0','sees none of them while the switch is off')
    tap('^Settings$'); scroll_to('What File by File can see'); tap('What File by File can see'); time.sleep(1); shot('all-files-off'); scroll_to('^All files$'); tap('^Open that setting$'); time.sleep(2); shot('android-all-files'); tap('(?i)^(allow access to manage all files|allow management of all files)$'); time.sleep(1.5); shot('android-all-files-on'); back(); time.sleep(3)
    app(); wait('Checking for|Looking (around|for)',60,gone=True); rows=mine('select name from file where source=2 order by name').split(); print('     now sees:',rows); print('     as the app has them:',mine("select id||' '||name||' added '||((strftime('%s','now')*1000-added)/86400000)||' changed '||((strftime('%s','now')*1000-modified)/86400000) from file where source=2").split('\n'))
    ok('plans.zip' in rows and all(f'bill_{i}.pdf' in rows for i in range(3)),'sees the zip and the PDFs'); ok(not [r for r in rows if r in ('chat.db.crypt14','notes.pdf','secret.pdf')],'leaves the chat backup, the app folder and the hidden file alone')
    ok(mine("select count(*) from file where folder='Documents/Bills'")==str(len(sh('ls /sdcard/Documents/Bills').split())),'nothing in Bills counted twice')
    before=trashed(); tap('^Buckets$'); scroll_to('^Old documents$'); tap('^Old documents$'); time.sleep(1.5); m=wait('^bill_2.pdf$'); ok(bool(m),'the PDF is under old documents'+('' if m else f': {texts()}'))
    if not m: where(); return
    xy(mid(m[1])); tap('^Bin$'); time.sleep(1); ok(bool(wait('go to trash first')),'says it goes to the trash'); tap('^Yes, bin 1$'); time.sleep(1); back(); back()
    there=lambda: 'bill_2.pdf' in sh('ls /sdcard/Documents/Bills').split(); tap('^Bin pile waiting'); time.sleep(1); shot('bin-other-files'); ok(not [t for t in texts() if 'for good' in t],'nothing about deleting for good'); tap('^Move 1 other file to trash'); time.sleep(1); shot('other-files-question')
    tap('^Move 1 to trash$'); time.sleep(1.5); ok(there() and trashed()==before,'the button does nothing until the box is ticked'); size0=sh('md5sum /sdcard/Documents/Bills/bill_2.pdf').split()[0]; tap("^I've checked them"); tap('^Move 1 to trash$'); ok(bool(wait('1 file moved to trash',30)),'app reports 1 moved'); shot('other-file-moved')
    ok(not there() and trashed()==sorted(before+['bill_2.pdf']),f"it is in Android's own trash on the disk, not deleted: {trashed()}")
    app(); tap('^More$'); tap('^In the trash$'); time.sleep(1.5); print('     the app remembers:',mine('select id,name,folder from trashed').split('\n')); tap('^bill_2.pdf$'); tap('^Put 1 back$'); ok(bool(wait('1 file put back',20)),'app reports it put back'); ok(there() and trashed()==before and sh('md5sum /sdcard/Documents/Bills/bill_2.pdf').split()[0]==size0,'it is back where it was, unchanged')
    sh('rm -rf /sdcard/Android/media/com.example.chat /sdcard/Download/.hidden /sdcard/Download/plans.zip')
def pages():
    app(); tap('^Settings$'); time.sleep(1); shot('settings'); back(); tap('^How it works$'); time.sleep(1); shot('how'); back(); tap('^More$'); shot('more')
    ok(5<=len([t for t in texts() if t in ('In the trash','History','How it works','About','Review','Support')])<=6,'six buttons on More'); tap('^History$'); time.sleep(1); shot('history'); back(); tap('^About$'); time.sleep(1); shot('about')
    for p in ('Credits','Privacy',"What's New"): tap(f'^{p}$'); time.sleep(1.2); shot(p.lower().replace("'",'').replace(' ','-')); back()
def health():
    log=adb('logcat','-d'); bad=[c for c in log.split('FATAL EXCEPTION')[1:]]; ours=[c for c in bad if f'Process: {PKG},' in c[:400]]; ok(not ours,'no crashes'); print(''.join('     crash: '+l[l.find('AndroidRuntime:')+15:][:230]+'\n' for c in bad for l in c.splitlines()[:26] if 'AndroidRuntime' in l),end='')
    print('     killed or died:',[l[-170:] for l in log.splitlines() if re.search(r'(Process|Killing).*'+re.escape(PKG)+r'.*(died|dep|anr|crash)|ANR in',l)][:6]); pid=[l for l in log.splitlines() if re.search(r'IMG_|Screenshot_|bill_|holiday',l) and 'filebyfile' in l and not re.search(r'adbd|sqlite|shell|uiautomator|input',l)]; ok(not pid,'no file names in the app log'+(': '+pid[0][:160] if pid else ''))
    ok('INTERNET' not in sh(f'dumpsys package {PKG} | grep permission'),'no internet permission on the installed app')
ALL=[setup,deny,partial,allow,dashboard,buckets,duplicates,restore,quick,resume,stack,finish,big,protect,folder,pages,viewer,apps,unseen,everything,crowd,aim,flood,health]
if __name__=='__main__':
    names=sys.argv[3:]
    for f in ALL:
        if names and f.__name__ not in names: continue
        print('--',f.__name__,flush=True)
        try: f()
        except (SystemExit,Exception) as e:
            fails+=1; print('FAIL',f.__name__,repr(e),flush=True); shot('stopped')
            if f in (setup,allow): break
    print('ALL GOOD' if not fails else f'{fails} PROBLEMS'); sys.exit(1 if fails else 0)
