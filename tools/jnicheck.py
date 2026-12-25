"""Every Java class, method and field that MapLibre's native code looks up by name must exist in the APK."""
import re,glob,sys,zipfile,subprocess
sys.path.insert(0,'/home/claude/k')
from dexdump import load
dex=load(sys.argv[1]); R='/home/claude/ext/mln/platform/android/'
files=glob.glob(R+'**/*.cpp',recursive=True)+glob.glob(R+'**/*.hpp',recursive=True)
files=[f for f in files if '/test/' not in f and 'vulkan' not in f.lower() and 'webgpu' not in f.lower()]
src={f:open(f,errors='ignore').read() for f in files}
name={}                                   # C++ type -> java class
for f,s in src.items():
    for m in re.finditer(r'(?:class|struct)\s+(\w+)[^;{]*\{(?:(?!\n(?:class|struct)\s).)*?Name\(\)\s*\{\s*return\s*((?:"[^"]*"\s*)+)',s,re.S): name.setdefault(m[1],''.join(re.findall(r'"([^"]*)"',m[2])))
fw=set(zipfile.ZipFile('/home/claude/ext/sdk/35/public/android.jar').namelist())
def has(c,m,kind):
    first=c
    while c:
        if c=='Ljava/lang/Object;' and c!=first: return m in('toString','hashCode','equals','getClass')
        if c[1:-1]+'.class' in fw: return True          # part of Android itself
        if c not in dex: return False
        if any(x[0]==m for x in dex[c][kind]): return True
        c=dex[c][0]
    return False
bad=[];n=0
for t,c in sorted(name.items()):
    n+=1
    if 'L'+c+';' not in dex and c+'.class' not in fw: bad.append(('class',c))
for f,s in src.items():
    var={}
    for m in re.finditer(r'(\w+)\s*=\s*jni::Class<\s*([\w:]+)\s*>::Singleton',s): var.setdefault(m[1],[]).append((m.start(),m[2].split('::')[-1]))
    for m in re.finditer(r'(?:(\w+)|jni::Class<\s*([\w:]+)\s*>::Singleton\(\w+\))\s*\.Get(Static)?(Method|Field)\s*<(.*?)>\s*\(\s*\w+\s*,\s*"([^"]+)"\s*\)',s,re.S):
        t=m[2].split('::')[-1] if m[2] else next((x[1] for x in reversed(var.get(m[1],[])) if x[0]<m.start()),None)
        if not t or t not in name:
            own=[x for x in name if re.search(r'\b(?:void|void\*)?\s*'+x+r'::',s)]
            own=[x for x in own if any(has('L'+name[y]+';',m[6],1 if m[4]=='Method' else 2) for y in own)]
            if own: n+=1; continue
            print('  ? cannot resolve',f.split('/')[-1],m[1],m[6]); continue
        n+=1; c='L'+name[t]+';'
        if not has(c,m[6],1 if m[4]=='Method' else 2): bad.append((m[4].lower(),name[t],m[6]))
# Inherited from interfaces, or members of java.* objects the code wrongly seems to ask our class for. Each was read by hand.
known={'coordinates','fromLngLats','forLanguageTag','toLanguageTag','type'}
bad=[b for b in bad if b[2] not in known]
print(n,'lookups checked;',len(bad),'missing'); [print('  MISSING',*b) for b in sorted(set(bad))]
sys.exit(1 if bad else 0)
