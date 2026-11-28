
from PIL import Image
import sys
S2=sys.argv[1]; RES=sys.argv[2]
def put(src,dst):
    v=Image.open(src).convert('RGBA').resize((256,256),Image.LANCZOS)
    c=Image.new('RGBA',(480,480),(0,0,0,0)); c.paste(v,(112,112),v); c.save(dst,optimize=True)
for i in range(6): put(f'{S2}/v{i:02d}.png', f'{RES}/drawable-nodpi/splash_f{i}.png')
put(f'{S2}/v00.png', f'{RES}/drawable-nodpi/splash_still.png')
