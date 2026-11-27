
import json, subprocess, sys, os, random
import numpy as np
SR=44100
S='/home/metavitae/SoundPortrait/www/samples/'
OUT=sys.argv[1]; os.makedirs(OUT, exist_ok=True)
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
    return a[i]*(1-fr)+a[i+1]*fr
class Buf:
    def __init__(s,sec,wrap=True): s.b=np.zeros(int(sec*SR),np.float32); s.wrap=wrap
    def put(s,sig,t,g,maxlen=None):
        if maxlen:
            L=int(maxlen*SR); sig=sig[:L].copy()
            if len(sig)==L: f=min(len(sig),int(0.06*SR)); sig[-f:]*=np.linspace(1,0,f)
        n=len(s.b); st=int(t*SR)%n if s.wrap else int(t*SR); e=st+len(sig)
        if e<=n: s.b[st:e]+=sig*g
        elif s.wrap: k=n-st; s.b[st:]+=sig[:k]*g; s.b[:e-n]+=sig[k:]*g
        else: s.b[st:]+=sig[:n-st]*g
def norm(b,p): m=np.max(np.abs(b)); return b*(p/m) if m>0 else b
def save(name,b,q='4'):
    b=np.clip(b,-1,1).astype(np.float32)
    subprocess.run(['ffmpeg','-v','quiet','-y','-f','f32le','-ar',str(SR),'-ac','1','-i','-','-c:a','libvorbis','-q:a',q,OUT+'/'+name+'.ogg'],input=b.tobytes())
    print(name, round(len(b)/SR,1),'s', os.path.getsize(OUT+'/'+name+'.ogg')//1024,'KB')

MAJ=[0,2,4,5,7,9,11]
# chords as scale-degree roots (0=I) -> triad tones in semitones above key
def triad(key,deg,seventh=False):
    t=[MAJ[(deg+i)%7]+12*((deg+i)//7) for i in (0,2,4)] + ([MAJ[(deg+6)%7]+12*((deg+6)//7)] if seventh else [])
    return [key+x for x in t]
def scale_notes(key,lo,hi):
    return [m for m in range(lo,hi+1) if (m-key)%12 in MAJ]
PENT=[0,2,4,7,9]

def melody(rng,key,chords,rhythms,lo,hi,motif=None,vary=0.0,end_root=True):
    """returns list of (bar,step16,midi,len16). Chord tones on strong steps, stepwise scale motion otherwise, major pentatonic bias."""
    sc=scale_notes(key,lo,hi); out=[]; prev=None
    for bar,deg in enumerate(chords):
        ct=[m for m in sc if (m-key)%12 in [(x-key)%12 for x in triad(key,deg,True)]]
        rh = motif[bar%len(motif)] if motif else rhythms[rng.randrange(len(rhythms))]
        for j,(st,ln) in enumerate(rh):
            strong = st%4==0
            if prev is None: prev=rng.choice(ct)
            if strong or rng.random()<0.35:
                cand=sorted(ct,key=lambda m:abs(m-prev)+rng.random()*3)[:3]
            else:
                pool=[m for m in sc if (m-key)%12 in PENT]
                cand=sorted(pool,key=lambda m:abs(m-prev)+rng.random()*2.5)[:3]
                cand=[c for c in cand if c!=prev] or cand
            n=rng.choice(cand)
            if rng.random()<vary: n=min(hi,max(lo,n+rng.choice([-12,12]) if lo<=n-12 or n+12<=hi else n))
            if end_root and bar%4==3 and j==len(rh)-1:
                rs=[m for m in sc if (m-key)%12==(triad(key,deg)[0]-key)%12]; n=min(rs,key=lambda m:abs(m-prev))
            out.append((bar,st,n,ln)); prev=n
    return out

# ---------------------------------------------------------------- chip voices
def osc(hz,d,kind='sq',duty=0.5,vib=0.0,slide=0.0,decay=2.2,att=0.004):
    n=max(1,int(d*SR)); t=np.arange(n)/SR
    f=hz*(1+vib*np.sin(2*np.pi*5.5*t)*np.clip((t-0.08)*6,0,1))*(2**(slide*t/max(d,1e-3)/12))
    ph=np.cumsum(f/SR)%1
    if kind=='sq': w=np.where(ph<duty,1.0,-1.0)*0.8
    elif kind=='tri': w=4*np.abs(ph-0.5)-1
    elif kind=='saw': w=2*ph-1
    else: w=np.random.default_rng(int(hz*7+d*1000)).uniform(-1,1,n)
    env=np.minimum(1,t/att)*np.exp(-decay*t/max(d,0.05))
    rel=min(n,int(0.012*SR)); env[-rel:]*=np.linspace(1,0,rel)
    return (w*env).astype(np.float32)
def mhz(m): return 440*2**((m-69)/12)
def lp(x,a=0.35):
    y=np.empty_like(x); acc=0.0
    # one-pole lowpass (python loop is slow; use cumulative trick via lfilter-free approach)
    from itertools import accumulate
    return x if a>=1 else np.array(list(accumulate(x,lambda p,v:p+a*(v-p))),dtype=np.float32)

DRUMS={
 'k':lambda: osc(55,0.12,'sq',0.5,0,-18,3.5)*0.9,
 's':lambda: osc(2500,0.12,'nz',decay=4)*0.55 + np.pad(osc(200,0.06,'tri',slide=-5)*0.4,(0,int(0.12*SR)-int(0.06*SR))),
 'h':lambda: osc(9000,0.03,'nz',decay=5)*0.25,
 'o':lambda: osc(9000,0.12,'nz',decay=3)*0.22,
}
DC={}
def chip(name,bpm,key,form,leadkind='sq',duty=0.25,leadvol=0.16,seed=1,arp=True,swing=0.0,bass_pat=None):
    """form = list of sections: (chords per bar [scale-degree], drum pattern 16 chars or None, density 'lo'|'mid'|'hi', melody on?)"""
    rng=random.Random(seed); beat=60/bpm; st16=beat/4
    bars=sum(len(c) for c,_,_,_ in form); B=Buf(bars*4*beat)
    R={'lo':[[(0,6),(8,6)],[(0,4),(6,2),(8,8)],[(0,8),(10,4)],[(0,3),(4,4),(12,4)]],
       'mid':[[(0,2),(2,2),(4,4),(8,2),(10,2),(12,4)],[(0,3),(3,3),(6,2),(8,4),(12,2),(14,2)],[(0,4),(4,2),(6,2),(8,6),(14,2)],[(2,2),(4,2),(6,2),(8,4),(12,4)]],
       'hi':[[(0,2),(2,2),(4,2),(6,2),(8,2),(10,2),(12,4)],[(0,1),(2,1),(3,2),(5,3),(8,2),(10,2),(12,2),(14,2)],[(0,2),(3,2),(6,2),(8,2),(10,1),(11,1),(12,4)]]}
    t0=0.0; motifs={}
    for si,(chords,drum,dens,mel) in enumerate(form):
        # bass: root on 1, octave/fifth bounces
        for bi,deg in enumerate(chords):
            tb=t0+bi*4*beat; root=triad(key,deg)[0]-24
            while root<36: root+=12
            pat=bass_pat or [(0,0,3),(4,12,2),(6,0,2),(8,7,3),(12,12,2),(14,7,2)]
            for (s,iv,l) in pat: B.put(osc(mhz(root+iv),l*st16*0.9,'tri',decay=1.2),tb+s*st16,0.42)
            # chip arpeggio (fast broken chord) quietly, gives sparkle
            if arp and dens!='lo':
                ch=triad(key,deg,True)
                for s in range(0,16,1 if dens=='hi' else 2):
                    m=ch[s%4]+12
                    B.put(osc(mhz(m),st16*0.8,'sq',0.125,decay=4),tb+s*st16,0.045)
            # soft pad chord on lo sections
            if dens=='lo':
                for m in triad(key,deg): B.put(osc(mhz(m+12),4*beat,'tri',decay=0.6,att=0.08),tb,0.06)
            if drum:
                for s,c in enumerate(drum):
                    if c in DRUMS: B.put(DC.setdefault(c,DRUMS[c]()),tb+s*st16+(swing*st16 if s%2 else 0),0.5)
            if bi==len(chords)-1 and drum and si<len(form):  # little fill at section end
                for s in (12,13,14,15): B.put(DRUMS['s'](),tb+s*st16,0.25+0.05*(s-12))
        if mel:
            key_m=(mel,dens)
            mot=motifs.get(mel)
            notes=melody(rng,key,chords,R[dens],key+10,key+28,motif=mot,vary=0.15 if mot else 0)
            if mot is None:
                # remember this section's rhythm as its motif so the tune comes back recognisably (but its notes vary)
                motifs[mel]=[[(st,ln) for (b,st,n,ln) in notes if b==i] for i in range(len(chords))]
            for (b,st,n,ln) in notes:
                tt=t0+b*4*beat+st*st16+(swing*st16 if st%2 else 0); d=ln*st16*0.92
                B.put(osc(mhz(n),d,leadkind,duty,vib=0.004 if ln>=4 else 0,decay=1.4),tt,leadvol)
                B.put(osc(mhz(n),d,leadkind,0.5,decay=2.0),tt+0.13,leadvol*0.25)   # echo
        t0+=len(chords)*4*beat
    save(name,norm(B.b,0.72))

# PONGAR: easygoing 70s, C major, 112 bpm. I vi IV V / IV V I vi ...
I,ii,iii,IV,V,vi=0,1,2,3,4,5
chip('music_pongar',112,60,[
  ([I,vi,IV,V,I,vi,IV,V],'k...h.s.k.h.s.h.','mid','A'),
  ([IV,V,iii,vi,IV,V,I,I],'k.h.s.h.k.h.s.hh','mid','B'),
  ([I,vi,IV,V,I,vi,IV,V],'k...h.s.k.h.s.h.','hi','A'),
  ([vi,IV,I,V,vi,IV,ii,V],'k.......s.......','lo','C'),
 ],duty=0.5,leadvol=0.13,seed=11,swing=0.25)
# BLOCK BREAKAR: bright driving 80s, D major, 138 bpm
chip('music_breakar',138,62,[
  ([I,V,vi,IV,I,V,vi,IV],'k.h.s.hkk.h.s.h.','mid','A'),
  ([IV,IV,I,I,ii,ii,V,V],'k.hhs.hhk.hhs.ho','hi','B'),
  ([I,V,vi,IV,I,V,vi,IV],'k.h.s.hkk.h.s.h.','hi','A'),
  ([IV,V,iii,vi,ii,V,I,I],'k...s...k...s...','lo','C'),
 ],duty=0.25,leadvol=0.13,seed=23)
# TETRAR: calm and sunny (founder: v1 was maddening). F major, 100 bpm, soft triangle lead, lots of space, 4 different sections
chip('music_tetrar',100,65,[
  ([I,IV,I,V,vi,IV,ii,V],'k.......s...h...','lo','A'),
  ([IV,V,iii,vi,IV,V,I,I],'k...h...s...h...','mid','B'),
  ([vi,V,IV,I,ii,iii,IV,V],None,'lo','C'),
  ([I,IV,I,V,vi,IV,V,I],'k...h.h.s...h...','mid','A'),
 ],leadkind='tri',duty=0.5,leadvol=0.2,seed=37,arp=True)
# PINGBAR (founder: closest): keep it bright and bouncy, G major, 146 bpm, funky bass, bigger form
chip('music_pingbar',146,55,[
  ([I,I,IV,IV,I,I,V,IV],'k.hhs.hhk.hks.hh','mid','A'),
  ([IV,V,vi,vi,IV,V,I,I],'k.hhs.hhk.hhs.ho','hi','B'),
  ([I,I,IV,IV,I,I,V,IV],'k.hhs.hhk.hks.hh','hi','A'),
  ([ii,V,I,vi,ii,V,I,I],'k...s..hk.k.s...','lo','C'),
 ],duty=0.25,leadvol=0.14,seed=5,swing=0.12,bass_pat=[(0,0,2),(3,0,1),(4,12,2),(7,0,1),(8,7,2),(10,0,2),(12,12,2),(14,10,2)])

# ---------------------------------------------------------------- HOME: real instruments, happy. F major, 108 bpm, 16 bars
bpm=108; beat=60/bpm; key=65
prog=[I,V,vi,IV, I,V,IV,V, vi,IV,I,V, ii,IV,V,I]
H=Buf(len(prog)*4*beat)
rng=random.Random(3)
for bar,deg in enumerate(prog):
    t0=bar*4*beat; ch=triad(key,deg)
    # piano: bouncy off-beat chords
    for k in (0.5,1.5,2.5,3.5):
        for n in ch: H.put(pitched('piano',n),t0+k*beat,0.11,0.45*beat)
    # bass: root, then walk up to the next chord
    r=ch[0]-24
    while r<38: r+=12
    for (b,iv,l) in [(0,0,1.4),(1.5,7,0.5),(2,12,0.9),(3,7,0.5),(3.5,4,0.5)]:
        H.put(pitched('ebass',r+iv-12 if r+iv-12>=28 else r+iv),t0+b*beat,0.5,l*beat)
    # nylon: happy 8th arpeggio up high
    arp=[ch[0]+12,ch[1]+12,ch[2]+12,ch[1]+24]
    for i in range(8): H.put(pitched('nylon',arp[i%4]),t0+i*beat/2,0.1 if i%2 else 0.13,beat)
    # drums: light pop groove
    for i in range(4):
        H.put(load('shared/kick_1.ogg'),t0+i*beat,0.42 if i in (0,2) else 0)
        H.put(load('shared/shaker_1.ogg'),t0+i*beat+beat/2,0.16)
    H.put(load('shared/clap_1.ogg'),t0+beat,0.2); H.put(load('shared/clap_1.ogg'),t0+3*beat,0.2)
# melodies: flute in the first half, trumpet answers in the second (real instruments)
mel=melody(rng,key,prog,[[(0,4),(4,2),(6,2),(8,8)],[(0,2),(2,2),(4,4),(8,4),(12,4)],[(0,6),(6,2),(8,4),(12,4)]],key+7,key+24)
for (b,st,n,ln) in mel:
    inst='flute' if b<8 else 'trumpet'
    if inst=='trumpet' and n>key+19: n-=12
    H.put(pitched(inst,n),b*4*beat+st*beat/4,0.17 if inst=='flute' else 0.14,ln*beat/4*0.95)
save('music_home',norm(H.b,0.8))

# ---------------------------------------------------------------- score screen: both happy (win = fanfare, end = friendly "nice one")
def sting(win):
    T=4.0; s=Buf(T,wrap=False); key=67
    if win:
        for i,n in enumerate([67,71,74,79]): s.put(pitched('trumpet',n),0.14*i,0.3,0.5 if i<3 else 2.5)
        for n in triad(key,I): s.put(pitched('piano',n),0.56,0.25,T); s.put(pitched('piano',n+12),0.56,0.18,T)
        s.put(load('rock/crash_1.ogg'),0.56,0.25); s.put(load('shared/kick_1.ogg'),0.56,0.45)
    else:
        for i,(deg,t) in enumerate([(IV,0.0),(V,0.45),(I,0.9)]):
            for n in triad(key,deg): s.put(pitched('piano',n),t,0.22,T-t)
        for i,n in enumerate([72,74,71,67]): s.put(pitched('nylon',n),0.22*i,0.25,1.6)
        s.put(load('shared/shaker_1.ogg'),0.9,0.2)
    b=s.b; f=int(0.4*SR); b[-f:]*=np.linspace(1,0,f); return norm(b,0.85)
save('music_win',sting(True)); save('music_end',sting(False))
