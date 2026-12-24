"""Side-by-side screenshots: shot.py out.png file1 file2 ..."""
import sys
from PIL import Image
a=[Image.open(f).convert('RGB') for f in sys.argv[2:]]; a=[i.resize((i.width//2,i.height//2)) for i in a]
w=Image.new('RGB',(sum(i.width+8 for i in a),max(i.height for i in a)),'gray');x=0
for i in a: w.paste(i,(x,0)); x+=i.width+8
w.save(sys.argv[1])
