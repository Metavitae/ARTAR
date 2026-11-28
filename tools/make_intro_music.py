
import json, subprocess, sys, os
import numpy as np
SR=44100
S='/home/metavitae/SoundPortrait/www/samples/'
OUT=sys.argv[1]
man=json.load(open(S+'manifest.json'))
_c={}
def load(f):
    if f in _c: return _c[f]
    raw=subprocess.run(['ffmpeg','-v','quiet','-i',S+f,'-f','f32le','-ac','1','-ar',str(SR),'-'],capture_output=True).stdout
    a=np.frombuffer(raw,dtype=np.float32).copy(); _c[f]=a; return a
def pitched(inst, midi):
    notes=man[inst]['notes']; n=min(notes,key=lambda x:abs(x['midi']-midi))
    a=load(n['file']); r=2**((midi-n['midi'])/12)
    idx=np.arange(0,len(a)-1,r); i=idx.astype(int); fr=idx-i
    return (a[i]*(1-fr)+a[i+1]*fr).astype(np.float32)
T=21.5; N=int(T*SR)
band=np.zeros(N,np.float32); gtr=np.zeros(N,np.float32); fx=np.zeros(N,np.float32)
def put(buf,sig,t,g,L=None):
    if L: 
        n=int(L*SR); sig=sig[:n].copy()
        f=min(len(sig),int(0.015*SR)); sig[-f:]*=np.linspace(1,0,f)
    s=int(t*SR); e=min(N,s+len(sig))
    if s<N: buf[s:e]+=sig[:e-s]*g
used=set()
def U(f): used.add(f); return load(f)
def P(inst,m): 
    notes=man[inst]['notes']; n=min(notes,key=lambda x:abs(x['midi']-m)); used.add(n['file']); return pitched(inst,m)
# ---- synth game sounds (original blips, like the page's)
def tone(t,f,dur,kind='sine',vol=.2,f2=None):
    n=int(dur*SR); tt=np.arange(n)/SR
    fr=f*(f2/f)**(tt/dur) if f2 else np.full(n,f)
    ph=np.cumsum(fr/SR)%1
    w={'sine':np.sin(2*np.pi*ph),'square':np.where(ph<.5,1.,-1.)*.6,'saw':2*ph-1,'tri':4*np.abs(ph-.5)-1}[kind]
    env=np.minimum(1,tt/0.01)*np.exp(-5*tt/dur)
    put(fx,(w*env).astype(np.float32),t,vol)
def noise(t,dur,vol=.15,bright=1.0):
    n=int(dur*SR); w=np.random.default_rng(int(t*1000)).uniform(-1,1,n)
    if bright<1: 
        k=max(1,int(1/bright)); w=np.convolve(w,np.ones(k)/k,'same')
    put(fx,(w*np.exp(-5*np.arange(n)/n)).astype(np.float32),t,vol)
def Nf(n): return 440*2**((n-69)/12)
tone(.2,55,1.8,'saw',.05,110); noise(.62,.08,.25); tone(1.2,880,.25,'sine',.05,1760)
tone(4.1,90,1.1,'sine',.45,38); noise(4.1,.9,.12,.05)
# KITHE PRESENTS: real strings + harp swell (A minor 9 voicing from the page, on real instruments)
for i,n in enumerate([45,52,55,59,60]): put(band,P('strings',n+12),5.0+i*.03,.10,2.2)
for i,n in enumerate([57,64,69,76]): put(band,P('harp',n),5.0+i*.09,.16,2.0)
tone(6.7,1200,.45,'sine',.18,70); noise(7.1,.06,.2)
# ---- the band: original fast three-chord punk tune, 180 bpm downstrokes (E E A B | E E A B), real samples
BEAT=60/180; S0=8.1
for i in range(4): put(band,U('shared/rim_1.ogg'),S0-(4-i)*BEAT,.55)       # stick count-in
prog=[40,40,45,47,40,40,45,47]
bars=int((19.4-S0)//(4*BEAT))
def chord(root,dur,vel):
    sig=None
    for iv in (0,7,12):
        s=P('eguitar',root+12+iv)[:int(dur*SR)]
        sig=s if sig is None else (sig[:len(s)] if len(sig)>len(s) else sig)+ (s[:len(sig)] if len(s)>len(sig) else s)
    return sig*vel
for b in range(bars):
    root=prog[b%len(prog)]
    for e in range(8):
        t=S0+b*4*BEAT+e*BEAT/2
        put(gtr,chord(root,BEAT/2*.92,1 if e%2==0 else .82),t,1.0,BEAT/2*.92)
        put(band,P('ebass',root-12 if root-12>=28 else root),t,.55,BEAT/2*.85)
        put(band,U('shared/hat_1.ogg'),t,.22)
        if e in (0,4): put(band,U('rock/rkick_1.ogg'),t,.75)
        if e in (2,6): put(band,U('shared/snare_1.ogg'),t,.55)
        if b==bars-1 and e>=4: put(band,U('shared/snare_2.ogg'),t+BEAT/4,.45)
    if b==0: put(band,U('rock/crash_1.ogg'),S0,.45)
end=S0+bars*4*BEAT
put(band,U('rock/crash_1.ogg'),end,.5); put(band,U('rock/rkick_1.ogg'),end,.8)
put(gtr,chord(40,2.6,1.1),end,1.0,2.6); put(band,P('ebass',28),end,.6,2.4)
# guitar amp: the clean recorded guitar driven hard (like a small tube amp), then a soft top cut
g=np.tanh(gtr*5.0)*0.33
k=6; g=np.convolve(g,np.ones(k)/k,'same').astype(np.float32)
# ---- game sounds on top (as the page)
noise(10.0,.35,.2); tone(10.0,Nf(88),.3,'square',.06,Nf(76))
for x in (11.7,12.5): tone(x,Nf(64),.09,'square',.12); noise(x,.05,.15)
noise(13.3,.6,.3,.3); tone(13.3,160,.5,'saw',.15,40)
for i,x in enumerate((13.9,14.5,15.1)): tone(x,Nf(76 if i%2==0 else 69),.08,'square',.13)
tone(15.7,Nf(81),.25,'square',.12); noise(15.7,.1,.25)
tone(16.45,Nf(76),.12,'square',.09); tone(17.2,Nf(69),.14,'square',.09)
for i,n in enumerate([69,72,74,76,79,81,84]): tone(17.4+i*.2,Nf(n),.14,'square',.05)
mix=band+g+fx*0.9
mix[-int(0.5*SR):]*=np.linspace(1,0,int(0.5*SR))
m=np.max(np.abs(mix)); mix=(mix*(0.89/m)).astype(np.float32)
subprocess.run(['ffmpeg','-v','quiet','-y','-f','f32le','-ar',str(SR),'-ac','1','-i','-','-c:a','libvorbis','-q:a','5',OUT],input=mix.tobytes())
print(os.path.getsize(OUT)//1024,'KB'); print('USED', sorted(used))
