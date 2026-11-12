import subprocess,time,pathlib,json,re
adb=str(pathlib.Path('.tools/android-sdk/platform-tools/adb.exe').resolve()); serial='7ce508a5'
def sh(*a): return subprocess.run([adb,'-s',serial,'shell',*map(str,a)],capture_output=True).stdout.decode('utf-8',errors='replace')
def count(): return len(re.findall(r'Window #\d+ Window\{[^\n]+ u0 io.github.minjj.oho\}:',sh('dumpsys','window')))
results=[]
sh('input','keyevent','KEYCODE_SLEEP');time.sleep(.6);results.append({'case':'screen_off','handle_windows':count()})
sh('input','keyevent','KEYCODE_WAKEUP');sh('wm','dismiss-keyguard');time.sleep(2.5);results.append({'case':'unlock','handle_windows':count()})
auto=sh('settings','get','system','accelerometer_rotation').strip();rot=sh('settings','get','system','user_rotation').strip()
try:
    sh('settings','put','system','accelerometer_rotation',0);sh('settings','put','system','user_rotation',1);time.sleep(1)
    results.append({'case':'landscape','handle_windows':count()})
finally:
    for key,value in [('user_rotation',rot),('accelerometer_rotation',auto)]:
        sh('settings','delete','system',key) if value=='null' else sh('settings','put','system',key,value)
time.sleep(1)
sh('am','start','-n','io.github.minjj.oho/.MainActivity');time.sleep(.5)
sh('input','tap',500,340);time.sleep(.6);results.append({'case':'stop','handle_windows':count()})
sh('input','tap',500,340);time.sleep(.6);results.append({'case':'restart','handle_windows':count()})
pathlib.Path('docs/device-evidence/lifecycle-results.json').write_text(json.dumps(results,indent=2),encoding='utf-8');print(json.dumps(results,indent=2))

