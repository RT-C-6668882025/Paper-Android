"""Run Paper's layout and text helpers on the JVM with synthetic OCR boxes."""
from pathlib import Path
import tempfile,subprocess,sys
root=Path(__file__).resolve().parent.parent
def src(n):return (root/'src'/(n+'.java')).read_text()
layout=src('PaperLayout').replace('import android.graphics.Bitmap;','').replace('import android.graphics.RectF;','')
page=src('PageText')
image=src('PaperImage')
intake=src('PaperIntake')
structure=src('TextStructure')
code=layout+"""
class RectF{
 float left,right,top,bottom;RectF(){}RectF(RectF r){set(r);}RectF(float l,float t,float r,float b){left=l;top=t;right=r;bottom=b;}
 void set(RectF r){left=r.left;right=r.right;top=r.top;bottom=r.bottom;}
 void union(RectF r){left=Math.min(left,r.left);right=Math.max(right,r.right);top=Math.min(top,r.top);bottom=Math.max(bottom,r.bottom);}
 float height(){return bottom-top;}float centerY(){return (top+bottom)/2;}float centerX(){return (left+right)/2;}
 boolean contains(float x,float y){return x>=left&&x<right&&y>=top&&y<bottom;}
}
class Bitmap{
 int getWidth(){throw new AssertionError();}int getHeight(){throw new AssertionError();}
 static Bitmap createScaledBitmap(Bitmap b,int w,int h,boolean f){throw new AssertionError();}
 void getPixels(int[] a,int b,int c,int d,int e,int f,int g){throw new AssertionError();}void recycle(){}
}
class PaperRecognition{
 static RectF toCanonical(RectF r,int rotation){return r;}
 static class Page {List<PaperLayout.Group> lines;}
 static class Word{
  String id,text;RectF rect;
  Word(String id,String text,float x,float y,float width){this.id=id;this.text=text;rect=new RectF(x,y,x+width,y+.018f);}
 }
}
class Check{
"""+structure[structure.index(" static final class Row"):structure.index(" static void annotate")]+"""
"""+image[image.index(' static boolean faded('):image.index(' private static Bitmap shadowNormalize')]+page[page.index(' static int[] parsePages('):page.index(' void generatePages(')]+page[page.index(' static String clean('):page.index(' void persist()')]+intake[intake.index(' static void appendWord('):intake.index(' void copySelection()')]+intake[intake.index(' String selectionText('):intake.index(' String selectedText()')]+r"""
 static void eq(String a,String b){if(!a.equals(b))throw new AssertionError(a+" != "+b);}
 public static void main(String[] args){
  List<Row> sample=Arrays.asList(
    new Row("语法复习",.2,.01,.7,.05),
    new Row("正文",.1,.07,.48,.09),new Row("续行",.1,.10,.45,.12),
    new Row("1. give up",.1,.13,.44,.15),new Row("2. give in",.1,.16,.44,.18),
    new Row("右栏",.6,.07,.9,.09),null,new Row("Unit 2",.6,.13,.85,.15),
    new Row("body",.6,.17,.95,.19),new Row("段落",.6,.25,.95,.27));
  int[] actual=groups(sample);
  if(!Arrays.equals(actual,new int[]{-1,2,2,3,4,5,0,-6,7,8}))throw new AssertionError(Arrays.toString(actual));
  if(groups(Collections.singletonList(new Row("第一章 基础",0,0,.6,.02)))[0]!=-1)throw new AssertionError();
  if(groups(Collections.singletonList((Row)null))[0]!=0)throw new AssertionError();
  System.out.println("PASS: headings, wrapped lines, numbered lists, column and paragraph breaks, missing source");
  for(String raw:new String[]{"1-4","1至4","1 – 4","1—4"})if(!Arrays.equals(parsePages(raw,4),new int[]{0,1,2,3}))throw new AssertionError(raw);
  if(!Arrays.equals(parsePages("3",5),new int[]{2}))throw new AssertionError();
  if(!Arrays.equals(parsePages("５－７，1、３; 5 至 6；3",20),new int[]{0,2,4,5,6}))throw new AssertionError();
  if(!pageLabel(parsePages("7,1-2,2～4",10)).equals("1–4、7 页"))throw new AssertionError();
  for(String raw:new String[]{"1 2","1,,3","2、","","0","4-3","2-6","1-2-3","-2","3-","a","9999999999999"})try{parsePages(raw,5);throw new AssertionError(raw);}catch(IllegalArgumentException ok){}
  if(faded(240,242)||faded(10,242)||!faded(160,228)||faded(35,110))throw new AssertionError();
  for(int low=96;low<=200;low++){
   int prev=-1;
   for(int i=0;i<256;i++){int y=stretch(i,low,225);if(y<prev||y>255||y<0)throw new AssertionError();prev=y;}
   if(stretch(225,low,225)-stretch(low,low,225)<=225-low)throw new AssertionError();
  }
  System.out.println("PASS: 19 page selection cases, 4 contrast gates, 105 monotonic tone curves");
  eq(clean("3.14"),"3.14");eq(clean("24.give up放弃"),"24. give up 放弃");
  eq(clean("他说Hello"),"他说 Hello");eq(clean("25 . give back"),"25. give back");
  for(int mode=0;mode<3;mode++)for(int seed=0;seed<20;seed++){
   List<PaperRecognition.Word> words=new ArrayList<>();StringBuilder expected=new StringBuilder();
   for(int col=0;col<(mode==0?1:2);col++)for(int i=0;i<8;i++){
    String id=""+col+i;float x=.08f+.47f*col,y=.1f+.08f*i+(mode==2?.035f*col:0);
    words.add(new PaperRecognition.Word(id+"a","give",x,y,.09f));
    words.add(new PaperRecognition.Word(id+"b","up",x+.106f,y,.056f));
    if(expected.length()>0)expected.append("\n");expected.append("give up");
   }
   Collections.shuffle(words,new Random(seed));PaperLayout.Analysis a=PaperLayout.analyze(words,null,0);
   PaperRecognition.Page p=new PaperRecognition.Page();p.lines=a.lines;
   eq(new Check().selectionText(a.readingOrder,p),expected.toString());
   for(int i=0;i<a.lines.size();i++)eq(a.lines.get(i).wordIds.get(0),""+(i/8)+(i%8)+"a");
  }
  System.out.println("PASS: 60 shuffled layouts, repeated words, line breaks and 4 formatting cases");
 }
}
"""
with tempfile.TemporaryDirectory() as d:
 f=Path(d)/'Check.java';f.write_text(code)
 cmd=['javac'] if len(sys.argv)==1 else ['java','-jar',sys.argv[1],'-1.8','-proc:none','-nowarn']
 subprocess.run(cmd+['-d',d,str(f)],check=True)
 subprocess.run(['java','-cp',d,'studio.paper.workspace.Check'],check=True)

