from reportlab.pdfgen import canvas
from reportlab.lib.pagesizes import letter
from reportlab.lib.colors import HexColor, Color, white
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.platypus import Paragraph
from reportlab.lib.styles import ParagraphStyle
from reportlab.lib.utils import ImageReader
from pathlib import Path
import argparse
parser=argparse.ArgumentParser(description='Regenerate the static guide using fictional screenshots only.')
parser.add_argument('--screens',required=True,type=Path,help='Verified synthetic Android CI screenshot directory')
parser.add_argument('--output',type=Path,default=Path('app/src/main/res/raw/eden_anchor_guide.pdf'))
parser.add_argument('--fonts',type=Path,default=Path('/usr/share/fonts/truetype/artifacts'))
args=parser.parse_args()
out=args.output
out.parent.mkdir(parents=True,exist_ok=True)
for n,path in [('Inter',str(args.fonts/'inter/Inter_400Regular.ttf')),('InterBold',str(args.fonts/'inter/Inter_700Bold.ttf')),('Merri',str(args.fonts/'merriweather/Merriweather_700Bold.ttf'))]:
    pdfmetrics.registerFont(TTFont(n,path))
pdfmetrics.registerFontFamily('Inter',normal='Inter',bold='InterBold')
ink=HexColor('#183335'); teal=HexColor('#14696D'); soft=HexColor('#E2F2EE'); paper=HexColor('#FCFBF7'); muted=HexColor('#496667'); line=HexColor('#C8DDD7')
c=canvas.Canvas(str(out),pagesize=letter,pageCompression=1)
c.setTitle('Eden Anchor | A little guide')
c.setAuthor('Eden Anchor')
W,H=letter; M=44; CW=W-2*M
def para(text,x,top,w,size=11.2,leading=15.5,color=ink,bold=False):
    style=ParagraphStyle('p',fontName='InterBold' if bold else 'Inter',fontSize=size,leading=leading,textColor=color,spaceBefore=0,spaceAfter=0)
    q=Paragraph(text,style); _,h=q.wrap(w,1000); q.drawOn(c,x,top-h); return top-h
def title(text,x,y,size=23,color=ink):
    c.setFillColor(color);c.setFont('Merri',size);c.drawString(x,y,text)
def label(text,x,y,size=11,color=teal):
    c.setFillColor(color);c.setFont('InterBold',size);c.drawString(x,y,text)
def bg(page):
    c.setFillColor(paper);c.rect(0,0,W,H,fill=1,stroke=0)
    c.setFillColor(teal);c.rect(0,H-8,W,8,fill=1,stroke=0)
    c.setStrokeColor(line);c.line(M,43,W-M,43)
    c.setFillColor(muted); c.setFont('Inter',9);c.drawString(M,27,'Eden Anchor  •  Android preview 0.1.205  •  Dec. 31, 2026')
    c.drawRightString(W-M,27,f'{page} / 2')
def feature(x,top,w,h,heading,body):
    c.setFillColor(white);c.setStrokeColor(line);c.roundRect(x,top-h,w,h,9,fill=1,stroke=1)
    label(heading,x+12,top-21,11.7)
    end=para(body,x+12,top-31,w-24,10.5,14)
    assert end>=top-h+7,(heading,end,top-h)
bg(1)
title('Eden Anchor',M,733,34,teal)
intro='I made this app to help with things like remembering to take medication, keeping up with a daily routine, writing things down, and knowing who to reach out to when you need help. Life gets busy, and sometimes things just get hard. I hope having these tools in one place can make life a little easier for my wife, myself, and anyone else who finds them useful.'
y=para(intro,M,704,CW,12,17)
title('Some of what it does',M,y-24,18)
top=y-36; w=(CW-12)/2; h=86
feature(M,top,w,h,'Daily routines and reminders','Set times for medicine, eating, journaling or other things you need to do. Check them off or record what happened.')
feature(M+w+12,top,w,h,'Mood check-ins','Tap how you are feeling. Add a note if you want, and look back at how you have felt over time.')
feature(M,top-h-10,w,h,'Notebooks and journals','Make different notebooks for your thoughts, good things, goals or triggers. Write here or save a thought for your paper journal.')
feature(M+w+12,top-h-10,w,h,'Personal support plans','Write down what to do when you notice things getting hard, what helps you calm down and who you can reach out to.')
strip_top=top-2*h-24
label('App screens',M,strip_top-2,11.5)
screens=[('Today-populated','My routine'),('Check-in','Quick check-in'),('Notebook-shelf','My notebooks')]
im_dir=args.screens
# Keep genuine screenshots whole and labelled as examples, not real user records.
ih=strip_top-66-55
iw=ih*1080/2340
for i,(name,cap) in enumerate(screens):
    x=M+(CW/3)*i+(CW/3-iw)/2;y=strip_top-17-ih
    c.setFillColor(soft);c.roundRect(x-4,y-4,iw+8,ih+8,8,fill=1,stroke=0)
    c.drawImage(str(im_dir/(name+'.png')),x,y,width=iw,height=ih,mask='auto')
    c.setFont('InterBold',10);c.setFillColor(teal);c.drawCentredString(x+iw/2,y-16,cap)
c.setFillColor(muted);c.setFont('Inter',8.7);c.drawCentredString(W/2,62,'Screens from the app, using example information.')
c.showPage()

bg(2)
title('Other things it can do',M,738,25,teal)
y=714
def section(heading,body,top):
    label(heading,M,top,12.5);return para(body,M,top-9,CW,11.1,15.3)-20
y=section('People you can reach out to','Make a list of people you trust and what each person is good at helping with. Not everyone is the right person for every situation. You can call or text them if you need help, or just want someone to talk to.',y-9)
y=section('Good things, goals and helpful resources','Keep pictures and memories that mean something to you, things you want to work on, and links to helpful articles or books. There are also streaks if you like keeping track of your progress.',y)
y=section('Help remembering things','There are home-screen shortcuts, optional tap tags (NFC), and photos you can add to tasks. If you want, you can see how much time you spend on selected apps. You can also make a password-protected backup. A tap or photo does not prove you took your medicine.',y)
title('Things I am still working on',M,y-2,19)
y=para('I would like people on Android and iPhone to be able to connect, send a quick note or heart, and receive reminders to check on someone who asks for that kind of help. Those parts are still being built and tested, so do not rely on automatic alerts yet.',M,y-13,CW,11.1,15.5)
title('Suggestions',M,y-30,19)
y=para('If you have any ideas about what could help, or what I should do differently, I would like to hear them. For example:',M,y-42,CW,11.1,15.3)
for q in ['Things that would be helpful to keep track of.','Ways to help someone stay on track without overwhelming them.','Things that might be useful to talk about during therapy or appointments.']:
    y=para('•  '+q,M+5,y-5,CW-5,10.8,14.6)
box_top=y-17;box_h=97
c.setFillColor(soft);c.roundRect(M,box_top-box_h,CW,box_h,9,fill=1,stroke=0)
label('Privacy and limitations',M+12,box_top-19,11)
end=para('Your records stay on your phone by default. You choose what to share. This app is not meant to replace a therapist, doctor, or the people in your life. It does not give medical advice or monitor emergencies. Reminders can be delayed; keep your usual care plan and emergency contacts available.',M+12,box_top-28,CW-24,10.5,14.2)
assert end>=box_top-box_h+8,(end,box_top-box_h)
assert box_top-box_h>50,box_top-box_h
c.showPage();c.save()
print(out)
