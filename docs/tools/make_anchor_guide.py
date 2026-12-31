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
c.setAuthor('Joseph Eden')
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
    c.setFillColor(muted); c.setFont('Inter',9);c.drawString(M,27,'Eden Anchor  •  Personal-use Android preview 0.1.204  •  Dec. 31, 2026')
    c.drawRightString(W-M,27,f'{page} / 2')
def feature(x,top,w,h,heading,body):
    c.setFillColor(white);c.setStrokeColor(line);c.roundRect(x,top-h,w,h,9,fill=1,stroke=1)
    label(heading,x+12,top-21,11.7)
    end=para(body,x+12,top-31,w-24,10.5,14)
    assert end>=top-h+7,(heading,end,top-h)
bg(1)
title('Eden Anchor',M,733,34,teal)
c.setFillColor(muted);c.setFont('Inter',14);c.drawString(M,708,'A little help for everyday life.')
intro='I made this because I wanted something to help us with the little things that matter, even when I cannot be there. Think of it as a notebook, a daily routine, and a place to keep the things and people that help you stay grounded.'
y=para(intro,M,688,CW,12,17)
y=para('The goal is not to rely on an app forever. It is to make things easier while we find our own rhythm.',M,y-8,CW,11.5,16,teal,True)
title('What you can do now',M,y-24,18)
top=y-36; w=(CW-12)/2; h=86
feature(M,top,w,h,'Keep up with the day','Set medication and self-care reminders, journal time, daily tasks and repeat nudges. Record what actually happened.')
feature(M+w+12,top,w,h,'Check in with yourself','Pick how you feel, add a note if you want, and look back at mood history and everyday progress.')
feature(M,top-h-10,w,h,'Make your own notebooks','Write about good things, goals, triggers, hard days or anything you need. Keep a note to write on paper later.')
feature(M+w+12,top-h-10,w,h,'Have a plan ready','Save warning signs, helpful actions, grounding tools, resources and people who can help.')
strip_top=top-2*h-24
label('A look inside',M,strip_top-2,11.5)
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
c.setFillColor(muted);c.setFont('Inter',8.7);c.drawCentredString(W/2,62,'Screens from the test app with fictional example records.')
c.showPage()

bg(2)
title('Help when you need it',M,738,25,teal)
y=para('Not every conversation needs to be about something going wrong. Sometimes it is just nice to have someone to talk to.',M,714,CW,12,17)
def section(heading,body,top):
    label(heading,M,top,12.5);return para(body,M,top-9,CW,11.1,15.3)-20
y=section('Find the right person','Keep your own list of people and what each person is good at helping with. For example, someone to listen, someone to help with routines, or someone to talk to about a hard decision. Call or prepare a text to send when you want to reach out.',y-19)
y=section('Keep good things close','Add meaningful memories and photos, personal goals, helpful links and resources. Use optional streaks to notice the effort you are putting in. A missed day does not erase your progress.',y)
y=section('Make follow-through easier','Optional home-screen shortcuts, NFC tags, photo notes and local phone-use estimates can help you reflect on a routine. These are tools you choose to use, not proof of taking medication. Backups can be made with a passphrase; test recovery first.',y)
title('What is still being built',M,y-2,19)
y=para('I want us to be able to stay connected from our own phones, whether we use Android or iPhone. Think little notes, a heart, an “I love you,” and optional support notifications that each person agrees to. The connection and iPhone features are still being tested; automatic alerts are not ready to rely on.',M,y-13,CW,11.1,15.5)
title('I would love your input',M,y-30,19)
y=para('If you are using this or helping with our care, I would like to know what would actually be helpful:',M,y-42,CW,11.1,15.3)
for q in ['What routines or warning signs would be useful to record?','What kind of reminders or accountability feel helpful, rather than overwhelming?','What should stay private, and what might we choose to share during appointments?']:
    y=para('•  '+q,M+5,y-5,CW-5,10.8,14.6)
box_top=y-17;box_h=87
c.setFillColor(soft);c.roundRect(M,box_top-box_h,CW,box_h,9,fill=1,stroke=0)
label('A tool, not a replacement for people or care',M+12,box_top-19,11)
end=para('Personal records are kept locally by default. Sharing is optional. Anchor does not diagnose, give medication instructions, or monitor emergencies. Phone notifications can be delayed or disabled. Keep your usual care plan, medication guidance, and emergency contacts available outside the app.',M+12,box_top-28,CW-24,10.5,14.2)
assert end>=box_top-box_h+8,(end,box_top-box_h)
assert box_top-box_h>50,box_top-box_h
c.showPage();c.save()
print(out)
