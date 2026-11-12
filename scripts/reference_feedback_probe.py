import subprocess,time,pathlib
adb=str(pathlib.Path('.tools/android-sdk/platform-tools/adb.exe').resolve())
s='R54WC00CQ4Y'
def run(*args): return subprocess.run([adb,'-s',s,*args],capture_output=True)
run('shell','input','tap','400','510')
time.sleep(.3)
p=subprocess.Popen([adb,'-s',s,'shell','input','swipe','5','550','400','550','1800'],stdout=subprocess.DEVNULL)
time.sleep(.8)
pathlib.Path('docs/device-evidence/reference-during-gesture.png').write_bytes(run('exec-out','screencap','-p').stdout)
p.wait()
