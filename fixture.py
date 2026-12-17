from PIL import Image,ImageDraw,ImageFont
from pathlib import Path
Path('fixtures').mkdir(exist_ok=True)
for i,line in enumerate(['高等数学  课后习题','电路分析  期末试卷','学生证  学号  个人信息','概率论  随机变量与方差','周末的音乐会']):
 im=Image.new('RGB',(920,1200),'white' if i!=4 else 'skyblue')
 d=ImageDraw.Draw(im)
 d.text((54,60),line,font=ImageFont.truetype('C:/Windows/Fonts/msyh.ttc',58),fill='#162F41')
 if i!=4:
  for n in range(1,10):d.text((54,n*110+70),str(n)+'. '+['已知函数，求下列积分的值。','选择题：计算电流和电压。','仅供软件测试，虚构资料。','求出下列随机变量的概率。'][i],font=ImageFont.truetype('C:/Windows/Fonts/msyh.ttc',42),fill='#222222')
 im.save(f'fixtures/test{i}.jpg',quality=93)
Path('fixtures/duplicate.jpg').write_bytes(Path('fixtures/test1.jpg').read_bytes())
