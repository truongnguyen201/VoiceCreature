import sys
from PIL import Image
vs=sys.argv[2:]; ks=[int(c) for c in sys.argv[1]]
im=[[Image.open(f"shots/{v}_{k}.png").convert("RGB") for v in vs] for k in ks]
w=300 if len(ks)>1 else 420;h=int(w*im[0][0].height/im[0][0].width)
s=Image.new("RGB",(w*len(vs),h*len(ks)))
for r,row in enumerate(im):
    for c,i in enumerate(row): s.paste(i.resize((w,h),Image.LANCZOS),(c*w,r*h))
s.save("shots/sheet.png")
