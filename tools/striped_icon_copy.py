# ARTAR.io animated icon, striped-grille trick picture ("scanimation").
# 6 frames of the bounce A are cut into horizontal strips and interlaced into one picture.
# A grille of stripes with one thin clear slit per 6 strips slides down one strip at a time,
# so each frame shows in turn and the ball seems to move. The grille stripes are colour
# gradients across the ARTAR.io palette (magenta -> amber -> cyan, looping) and drift slowly.
from PIL import Image, ImageDraw, ImageFilter
import os, math
OUT = os.path.dirname(os.path.abspath(__file__)) + "/scan2"; os.makedirs(OUT, exist_ok=True)
S = 512; N = 4; SW = 8; PER = SW * N          # slit 8 px, period 32 px at 512
VOID = (4, 5, 13); PANEL = (10, 16, 34)
CYAN = (63, 244, 255); INK = (244, 247, 255); AMBER = (255, 147, 48); MAG = (255, 63, 180)
A0, A1, A2 = (110, 400), (256, 96), (402, 400)
ease = lambda t: 0 if t < 0 else 1 if t > 1 else t*t*(3-2*t)
def P(u):
    if u < .5: k = u/.5; return (A0[0]+(A1[0]-A0[0])*k, A0[1]+(A1[1]-A0[1])*k)
    k = (u-.5)/.5; return (A1[0]+(A2[0]-A1[0])*k, A1[1]+(A2[1]-A1[1])*k)

def frame(k):
    u = k/(N-1)
    lay = Image.new("RGBA", (S, S), (0, 0, 0, 0)); d = ImageDraw.Draw(lay)
    for i in range(-4, 5): d.line([(256+i*34, 372), (256+i*90, 470)], fill=MAG+(110,), width=3)
    for y in (382, 404, 432, 468): d.line([(70, y), (442, y)], fill=MAG+(110,), width=3)
    d.line([A0, A1, A2], fill=CYAN+(255,), width=34, joint="curve")
    lift = int(14*math.exp(-((u-.5)/.15)**2))
    d.rounded_rectangle([186, 264-lift, 326, 302-lift], 5, fill=INK+(255,))
    bx, by = P(u); d.rectangle([bx-32, by-32, bx+32, by+32], fill=AMBER+(255,))
    g = lay.filter(ImageFilter.GaussianBlur(6))
    return Image.alpha_composite(Image.alpha_composite(Image.new("RGBA", (S, S), VOID+(255,)), g), lay).convert("RGB")
frames = [frame(k) for k in range(N)]

# the printed picture: strips interlaced
pic = Image.new("RGB", (S, S))
for y in range(S): pic.paste(frames[(y//SW) % N].crop((0, y, S, y+1)), (0, y))
pic.save(f"{OUT}/ARTAR.io - striped icon, printed picture.png")

# the grille stripes: a palette gradient running left to right, dimmed so the picture reads through the slit
stops = [(0, MAG), (.33, AMBER), (.66, CYAN), (1, MAG)]   # loops, so the drifting gradient never jumps
def grad(x, shift):
    t = ((x/S) + shift) % 1.0
    for (a, ca), (b, cb) in zip(stops, stops[1:]):
        if a <= t <= b: f = (t-a)/(b-a); return tuple(int(ca[i]+(cb[i]-ca[i])*f) for i in range(3))
    return INK
def grille(j, shift=0.0, dim=.62):
    g = Image.new("RGBA", (S, S), (0, 0, 0, 0)); px = g.load()
    row = [grad(x, shift) for x in range(S)]
    for y in range(S):
        phase = (y - j*SW) % PER
        if phase < SW: continue                      # the clear slit shows frame j
        edge = min(phase - SW, PER - 1 - phase)      # soft dark edge next to each slit
        k = dim * (.45 + .55*min(1, edge/5))
        for x in range(S):
            c = row[x]; px[x, y] = (int(c[0]*k*.5), int(c[1]*k*.5), int(c[2]*k*.5), 255)
    return g
mask = Image.new("L", (S, S), 0); ImageDraw.Draw(mask).rounded_rectangle([0, 0, S-1, S-1], 112, fill=255)
def view(j, shift):
    v = Image.alpha_composite(pic.convert("RGBA"), grille(j, shift))
    bg = Image.new("RGBA", (S, S), PANEL+(255,)); bg.paste(v, (0, 0), mask); return bg.convert("RGB")

grille(0).save(f"{OUT}/ARTAR.io - striped icon, grille.png")
order = list(range(N)) + list(range(N-2, 0, -1))   # up the A and back, like a rally
order = order * 3
views = [view(j, i/len(order)) for i, j in enumerate(order)]   # the gradient drifts slowly too
for i, v in enumerate(views): v.save(f"{OUT}/v{i:02d}.png")
durs = [120]*len(views)
views[0].save(f"{OUT}/ARTAR.io - striped icon 512.webp", save_all=True, append_images=views[1:], duration=durs, loop=0, quality=90)
sm = [v.resize((192, 192), Image.LANCZOS) for v in views]
sm[0].save(f"{OUT}/ARTAR.io - striped icon 192.gif", save_all=True, append_images=sm[1:], duration=durs, loop=0)
print(len(views))
