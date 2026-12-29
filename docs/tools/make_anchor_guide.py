from reportlab.pdfgen import canvas
from reportlab.lib.colors import HexColor
from reportlab.lib.pagesizes import letter
from reportlab.platypus import Paragraph
from reportlab.lib.styles import ParagraphStyle
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.pdfbase import pdfmetrics
import os, sys
file=sys.argv[1] if len(sys.argv)>1 else 'app/src/main/res/raw/eden_anchor_guide.pdf'
os.makedirs(os.path.dirname(os.path.abspath(file)), exist_ok=True)
for name,path in [('Body','/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'),('Bold','/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'),('Title','/usr/share/fonts/truetype/dejavu/DejaVuSerif.ttf')]:
 pdfmetrics.registerFont(TTFont(name,path))
pdfmetrics.registerFontFamily('Body',normal='Body',bold='Bold',italic='Body',boldItalic='Bold')
C=canvas.Canvas(file,pagesize=letter)
C.setTitle('Eden Anchor | A little guide')
C.setAuthor('Eden Anchor')
W,H=letter
INK=HexColor('#18383B'); TEAL=HexColor('#126D70'); MUTED=HexColor('#496468'); PALE=HexColor('#E1F0ED'); PAPER=HexColor('#FBFCF9'); WHITE=HexColor('#FFFFFF')
M=47; WIDTH=W-2*M
def para(txt,x,y,w=WIDTH,size=11.3,leading=16.3,color=INK,font='Body'):
    style=ParagraphStyle('p',fontName=font,fontSize=size,leading=leading,textColor=color,spaceBefore=0,spaceAfter=0)
    p=Paragraph(txt,style)
    _,h=p.wrap(w,1000);p.drawOn(C,x,y-h)
    return y-h
def heading(txt,y,size=20):
    return para(txt,M,y,size=size,leading=size+5,font='Title',color=TEAL)-10
def page(n):
    C.setFillColor(PAPER);C.rect(0,0,W,H,fill=1,stroke=0)
    C.setFillColor(TEAL);C.rect(0,H-8,W,8,fill=1,stroke=0)
    C.setStrokeColor(HexColor('#C8DEDA'));C.line(M,44,W-M,44)
    C.setFillColor(MUTED);C.setFont('Body',8.8)
    C.drawString(M,28,'Eden Anchor  |  Personal-use preview 0.1.90  |  December 29, 2026')
    C.drawRightString(W-M,28,str(n)+' / 2')
def small_item(label,body,y):
    y=para(label,M,y,font='Bold',size=11.5,leading=15,color=TEAL)-2
    return para(body,M,y,size=11,leading=15.4)-11
page(1)
C.setFillColor(TEAL);C.roundRect(M,H-92,8,43,3,fill=1,stroke=0)
y=para('Eden Anchor',M+19,H-44,WIDTH-19,size=32,leading=38,font='Title',color=INK)
y=para('A little help for everyday life.',M+19,y-3,WIDTH-19,size=14.4,leading=19,color=TEAL)-24
y=heading('Why I made it',y)
y=para('I wanted a way to help my wife and myself keep up with the little things that matter, especially when life gets hard or I can’t be there. Not another app telling us what to do all day, and not something meant to replace the people already helping us.',M,y)-9
y=para('Think of it as a notebook, a routine reminder, and a place to keep the things and people that help you stay grounded. The goal is to make daily life a little easier, build independence over time, and ask for help when it’s needed.',M,y)-23
y=heading('What you can do with it today',y)
y=small_item('Make a routine that works for you','Set medication, self-care, journal or everyday reminders. Record what actually happened, with follow-up reminders and optional focus nudges. The app never decides what medication to take.',y)
y=small_item('Check in with yourself','Tap how you’re feeling, add a note if you want, and look back at recorded moods and days. Save different kinds of journal entries and mark thoughts to write down on paper later.',y)
y=small_item('Build a plan and find the right people','Keep warning signs, helpful actions, and a support circle. Note who is good for what kind of help, their strengths and boundaries. Reach out by call or a text you choose to send.',y)
y=small_item('Keep the good things close','Save personal notes, goals, memories in words, helpful articles, books and resources. Optional rotating reminders on Today and streaks recognize showing up, not being perfect.',y)
y=small_item('Make follow-through easier','Use a home-screen widget, optional NFC tags or photos alongside self-reported tasks. View estimated time in selected apps if you choose to grant access. A photo or NFC tap is not proof a medicine was taken.',y)
assert y>56,y
C.showPage()
page(2)
y=heading('Where we want to take it',H-51,23)
y=para('This is still something we’re building for personal use. These are the next ideas, not promises that everything works yet.',M,y,size=11.3,leading=16)-15
for label,body in [
 ('More ways to stay connected','Private pairing with people you choose, optional alerts for unconfirmed routines, and simple messages or reactions. It could be as simple as sending “I love you” during a busy day.'),
 ('Personal support without constant pressure','Different reminder intensities, optional distraction limits you can override, grounding activities and a rotation of meaningful photos. The idea is to need less help as you find your own rhythm.'),
 ('Keep it simple and keep your records','Easier updates that keep the app installed, portable encrypted backups and recovery, and personal preferences including how you want to be addressed.'),
 ]: y=small_item(label,body,y)
y-=3
y=heading('I’d really like your input',y)
y=para('If you’re part of our care team, I’d appreciate your honest thoughts. I’m building this around what I see at home, but I don’t want to assume I know what will help most.',M,y,size=11.3)-10
for q in ['What would you encourage us to track, and what should we avoid tracking?', 'Are there warning signs, routines or action plans that would be useful to record?', 'How can we make reminder accountability supportive without adding pressure?', 'What information, if any, would be useful to share at appointments?']:
 y=para('•  '+q,M+7,y,WIDTH-7,size=10.9,leading=15.3)-6
y-=9
# bottom no tiny text, padded card
note='The app is optional and personal. It is not a therapist, diagnosis tool, medication adviser or emergency service. It uses local private storage today; automatic supporter delivery and backup/recovery are not ready. Keep your usual care plan, emergency contacts, medication guidance and another copy of important information.'
style=ParagraphStyle('note',fontName='Body',fontSize=10.5,leading=15,textColor=INK)
p=Paragraph(note,style);_,h=p.wrap(WIDTH-28,500)
C.setFillColor(PALE);C.roundRect(M,y-h-32,WIDTH,h+32,12,fill=1,stroke=0)
para('One thing I want to be clear about',M+14,y-10,WIDTH-28,size=11.2,leading=14,font='Bold',color=TEAL)
p.drawOn(C,M+14,y-23-h)
assert y-h-32>56,y
C.showPage();C.save()
print(file)
