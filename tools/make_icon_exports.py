
import sys, os, subprocess
from PIL import Image
IC=sys.argv[1]; RES=sys.argv[2]; WK=sys.argv[3]
S2=IC+'/scan2'
os.makedirs(RES+'/drawable-nodpi', exist_ok=True)
# splash: one rally of the A (6 steps), the picture inside Android's round mask (2/3 of the 240 dp area)
for i in range(6):
    v=Image.open(f'{S2}/v{i:02d}.png').convert('RGBA').resize((300,300),Image.LANCZOS)
    c=Image.new('RGBA',(480,480),(0,0,0,0)); c.paste(v,(90,90),v); c.save(f'{RES}/drawable-nodpi/splash_f{i}.png',optimize=True)
still=Image.open(f'{S2}/v00.png').convert('RGBA').resize((300,300),Image.LANCZOS)
c=Image.new('RGBA',(480,480),(0,0,0,0)); c.paste(still,(90,90),still); c.save(f'{RES}/drawable-nodpi/splash_still.png',optimize=True)
# store and social exports
views=[Image.open(f'{S2}/v{i:02d}.png').convert('RGB') for i in range(18)]
views[0].save(f'{WK}/ARTAR.io - striped icon 512 (2026-11-28).gif',save_all=True,append_images=views[1:],duration=120,loop=0)
os.system(f'cp "{S2}/ARTAR.io - striped icon 512.webp" "{WK}/ARTAR.io - striped icon 512 (2026-11-28).webp"')
fr=IC+'/fr'; os.makedirs(fr,exist_ok=True)
for loop in range(3):
    for i,v in enumerate(views):
        n=loop*18+i
        sq=Image.new('RGB',(1080,1080),(4,5,13)); sq.paste(v.resize((720,720),Image.LANCZOS),(180,180)); sq.save(f'{fr}/s{n:03d}.png')
        tl=Image.new('RGB',(1080,1920),(4,5,13)); tl.paste(v.resize((840,840),Image.LANCZOS),(120,540)); tl.save(f'{fr}/t{n:03d}.png')
for k,name in (('s','loop square 1080'),('t','loop 9x16 1080x1920')):
    subprocess.run(['ffmpeg','-v','quiet','-y','-framerate',str(1000/120),'-i',f'{fr}/{k}%03d.png','-c:v','libx264','-pix_fmt','yuv420p','-r','25','-crf','18',f'{WK}/ARTAR.io - striped icon {name} (2026-11-28).mp4'])
print(sorted(os.listdir(WK)))
