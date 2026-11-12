import subprocess,time,pathlib,json,xml.etree.ElementTree as ET,re
adb=str(pathlib.Path('.tools/android-sdk/platform-tools/adb.exe').resolve()); serial='7ce508a5'
out=pathlib.Path('docs/device-evidence')
def run(*a): return subprocess.run([adb,'-s',serial,*map(str,a)],capture_output=True).stdout.decode('utf-8',errors='replace')
def shell(*a): return run('shell',*a)
def ui():
    shell('uiautomator','dump','/sdcard/oho-ui.xml')
    return shell('cat','/sdcard/oho-ui.xml')
def capture(name):
    result=subprocess.run([adb,'-s',serial,'exec-out','screencap','-p'],capture_output=True)
    (out/(name+'.png')).write_bytes(result.stdout)
def texts(xml): return [e.get('text') for e in ET.fromstring(xml).iter('node') if e.get('text')]
def focus(): return '\n'.join(l.strip() for l in shell('dumpsys','window').splitlines() if 'mCurrentFocus=' in l)
records=[]
shell('am','start','-n','io.github.minjj.oho/.MainActivity');time.sleep(.5)
for i in range(5):
    shell('input','tap',500,730);time.sleep(.25)
    before=texts(ui())
    shell('input','swipe',5,960,250,960,180);time.sleep(.4)
    after=texts(ui())
    records.append({'case':'left_back_'+str(i+1),'started_in_handle':'왼쪽 핸들' in before,'returned_home':'Minjj Gesture' in after,'status':[t for t in after if '최근 동작' in t]})
# Outside handle uses system Back, not our action executor.
shell('input','tap',500,730);time.sleep(.25)
shell('input','swipe',5,450,250,450,180);time.sleep(.4)
records.append({'case':'outside_handle_system_back','returned_home':'Minjj Gesture' in texts(ui())})
# Right Back from a handle subpage.
shell('input','tap',500,730);time.sleep(.25)
shell('input','swipe',1195,960,950,960,180);time.sleep(.4)
records.append({'case':'right_back','returned_home':'Minjj Gesture' in texts(ui())})
# Long straight is NONE in the existing settings: stay in subpage.
shell('input','tap',500,730);time.sleep(.25)
p=subprocess.Popen([adb,'-s',serial,'shell','input','swipe','5','960','250','960','1600'],stdout=subprocess.DEVNULL)
time.sleep(1.2);capture('test-feedback');p.wait();time.sleep(.4)
records.append({'case':'long_none','stayed_in_handle':'Minjj Gesture' not in texts(ui())})
shell('input','keyevent',4);time.sleep(.3)
# User mappings: left up=RECENTS, left down=HOME.
for label,y in [('diagonal_up',710),('diagonal_down',1210)]:
    shell('am','start','-n','io.github.minjj.oho/.MainActivity');time.sleep(.5)
    shell('input','swipe',5,960,250,y,180);time.sleep(.6)
    records.append({'case':label,'focus':focus()})
shell('am','start','-n','io.github.minjj.oho/.MainActivity');time.sleep(.5)
capture('test-after'); (out/'test-after.xml').write_text(ui(),encoding='utf-8')
logs=run('logcat','-d','-s','MinjjGesture:I','*:S');(out/'actions.log').write_text(logs,encoding='utf-8')
(out/'test-results.json').write_text(json.dumps(records,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(records,ensure_ascii=False,indent=2));print(logs)
