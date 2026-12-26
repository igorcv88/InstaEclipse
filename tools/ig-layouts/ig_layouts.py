#!/usr/bin/env python3
"""Prints Instagram's own layouts that hold a view id, as an indented tree.

The APK keeps its compiled layouts in one compressed file (assets/layouts.bin.spo), so jadx and
apktool don't show them. Read only; nothing is run from the APK.

    aapt2 dump resources base.apk > res.txt
    python3 tools/ig-layouts/ig_layouts.py base.apk res.txt reel_viewer_header toolbar_buttons_container
"""
import lzma,re,struct,sys,zipfile
if len(sys.argv)<4: sys.exit(__doc__)
N={}
for l in open(sys.argv[2],errors='replace'):
    m=re.match(r'\s+resource (0x7f\w+) (\S+)',l)
    if m: N[int(m.group(1),16)]=m.group(2)
raw=zipfile.ZipFile(sys.argv[1]).read('assets/layouts.bin.spo')
b=lzma.LZMADecompressor().decompress(raw[raw.index(b'\xfd7zXZ\0'):])
docs=[];p=0
while p+8<=len(b):
    t,h,s=struct.unpack_from('<HHI',b,p)
    if t!=3 or s<8: p+=4 if p%4==0 else 1; continue
    docs.append((p,s)); p+=s
def strs(b,p):
    t,h,s,n,sc,fl,so,sto=struct.unpack_from('<HHIIIIII',b,p)
    out=[]
    for i in range(n):
        o=struct.unpack_from('<I',b,p+28+4*i)[0]; q=p+so+o
        if fl&0x100:
            q+=2 if b[q]&0x80 else 1
            l=b[q]; 
            if l&0x80: l=((l&0x7f)<<8)|b[q+1]; q+=1
            q+=1; out.append(b[q:q+l].decode('utf8','replace'))
        else:
            l=struct.unpack_from('<H',b,q)[0]; q+=2; out.append(b[q:q+2*l].decode('utf-16le','replace'))
    return out
def val(S,ty,d):
    if ty==3: return S[d]
    if ty==1: return '@'+N.get(d,hex(d))
    if ty==2: return '?'+N.get(d,hex(d))
    if ty==5: return '%.4g%s'%((d>>8 if d<0x80000000 else (d>>8)-(1<<24))*[1,2**-7,2**-15,2**-23][(d>>4)&3],['px','dp','sp','pt','in','mm'][d&15])
    if ty==4: return '%g'%struct.unpack('<f',struct.pack('<I',d))[0]
    if ty==16: return str(d if d<0x80000000 else d-(1<<32))
    if ty==18: return str(bool(d))
    return hex(d)
def dump(p,s):
    q=p+8;S=[];dep=0;L=[]
    while q<p+s:
        t,h,z=struct.unpack_from('<HHI',b,q)
        if z<8: break
        if t==1: S=strs(b,q)
        elif t==0x102:
            ns,nm,_as,asz,ac=struct.unpack_from('<IIHHH',b,q+16)
            A=[]
            for i in range(ac):
                a=q+16+_as+i*asz
                _,an,_r,_,_,ty,d=struct.unpack_from('<IIIHBBI',b,a)
                A.append(S[an]+'='+val(S,ty,d))
            L.append('  '*dep+S[nm].split('.')[-1]+' '+' '.join(A)); dep+=1
        elif t==0x103: dep-=1
        q+=z
    return '\n'.join(L)
def layid(name):  # by content
    r=[]
    want=[k for k,v in N.items() if v=='id/'+name]
    if not want: return r
    w=struct.pack('<I',want[0])
    for p,s in docs:
        if w in b[p:p+s]:
            r.append((p,s))
    return r
for w in sys.argv[3:]:
    for p,s in layid(w):
        print('#### %s @%d %d'%(w,p,s)); print(dump(p,s))
