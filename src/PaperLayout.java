package studio.paper.workspace;

import android.graphics.Bitmap;
import android.graphics.RectF;
import java.util.*;

/** Geometric document layout from positioned text and optional rendered page pixels. */
final class PaperLayout {
 static final class Group {
  final String kind,text,joinedText;
  String sourceBlock="";
  final int column;
  final RectF rect;
  final List<String> wordIds;
  Group(String kind,int column,RectF rect,List<String> ids,String text,String joinedText){
   this.kind=kind;this.column=column;this.rect=new RectF(rect);wordIds=Collections.unmodifiableList(new ArrayList<>(ids));this.text=text;this.joinedText=joinedText;
  }
 }
 static final class Cell {
  final int row,column;
  final RectF rect;
  final String text;
  final List<String> wordIds;
  Cell(int row,int column,RectF rect,List<PaperRecognition.Word> words){
   this.row=row;this.column=column;this.rect=new RectF(rect);
   List<String> ids=new ArrayList<>();
   for(PaperRecognition.Word w:words)ids.add(w.id);
   wordIds=Collections.unmodifiableList(ids);text=join(words);
  }
 }
 static final class Table {
  final RectF rect;
  final int rows,columns;
  final List<Cell> cells;
  Table(RectF r,int rows,int columns,List<Cell> cells){
   rect=new RectF(r);this.rows=rows;this.columns=columns;this.cells=Collections.unmodifiableList(new ArrayList<>(cells));
  }
 }
 static final class Analysis {
  final List<PaperRecognition.Word> readingOrder;
  final List<Group> lines,paragraphs;
  final List<Table> tables;
  final List<String> warnings;
  Analysis(List<PaperRecognition.Word> order,List<Group> lines,List<Group> paragraphs,List<Table> tables,List<String> warnings){
   readingOrder=Collections.unmodifiableList(order);this.lines=Collections.unmodifiableList(lines);this.paragraphs=Collections.unmodifiableList(paragraphs);
   this.tables=Collections.unmodifiableList(tables);this.warnings=Collections.unmodifiableList(warnings);
  }
 }
 static final class Row {
  final List<PaperRecognition.Word> words=new ArrayList<>();
  final RectF bounds=new RectF();
  int col;
  void add(PaperRecognition.Word w){if(words.isEmpty())bounds.set(w.rect);else bounds.union(w.rect);words.add(w);}
  void sort(){words.sort(Comparator.comparingDouble(w->w.rect.left));}
  String sourceBlock(){
   if(words.isEmpty())return "";
   String key=words.get(0).sourceBlock;
   for(PaperRecognition.Word w:words)if(!key.equals(w.sourceBlock))return "";
   return key;
  }
  Group line(){
   ArrayList<String> ids=new ArrayList<>();
   for(PaperRecognition.Word w:words)ids.add(w.id);
   Group g=new Group("line",col,bounds,ids,join(words),join(words));
   g.sourceBlock=sourceBlock();return g;
  }
 }
 private static boolean han(int ch){return Character.UnicodeScript.of(ch)==Character.UnicodeScript.HAN;}
 private static String join(List<PaperRecognition.Word> words){
  StringBuilder s=new StringBuilder();
  for(PaperRecognition.Word w:words){
   if(w.text.isEmpty())continue;
   int first=w.text.codePointAt(0);
   if(s.length()>0){
    int last=s.codePointBefore(s.length());
    if(!((han(first)&&han(last))||",.;:!?，。；：！？）)]}".indexOf(first)>=0||"（([{".indexOf(last)>=0))s.append(' ');
   }
   s.append(w.text);
  }
  return s.toString();
 }
 private static List<Row> rows(List<PaperRecognition.Word> words){
  List<PaperRecognition.Word> sorted=new ArrayList<>(words);
  sorted.sort(Comparator.comparingDouble(w->w.rect.centerY()));
  ArrayList<Row> out=new ArrayList<>();
  for(PaperRecognition.Word w:sorted){
   Row best=null;float distance=Float.MAX_VALUE;
   for(int i=out.size()-1;i>=Math.max(0,out.size()-6);i--){
    Row r=out.get(i);float d=Math.abs(w.rect.centerY()-r.bounds.centerY());
    if(d<=Math.max(w.rect.height(),r.bounds.height())*.5f&&d<distance){distance=d;best=r;}
   }
   if(best==null){best=new Row();out.add(best);}best.add(w);
  }
  out.sort(Comparator.comparingDouble(r->r.bounds.centerY()));for(Row r:out)r.sort();return out;
 }
 private static float medianWidth(List<Row> rows){
  List<Float> sizes=new ArrayList<>();for(Row row:rows)for(PaperRecognition.Word word:row.words)sizes.add(word.rect.height());
  if(sizes.isEmpty())return .02f;Collections.sort(sizes);return sizes.get(sizes.size()/2);
 }
 private static float gutter(List<Row> rows){
  // Reject a coincidental space inside a sentence. Require recurring sizable
  // whitespace, independent text on both sides and overlapping vertical extents.
  if(rows.size()<3)return -1;
  float height=medianWidth(rows),requiredGap=Math.max(.05f,height*2.0f);
  float bestScore=0,best=-1;
  for(int k=20;k<=80;k+=2){
   float split=k/100f;int left=0,right=0,paired=0,blocked=0;
   float lt=1,lb=0,rt=1,rb=0;int soloLeft=0,soloRight=0;float margin=0;
   for(Row row:rows){
    boolean l=false,r=false,c=false;float le=0,rs=1;
    for(PaperRecognition.Word w:row.words){
     if(w.rect.right<=split){l=true;le=Math.max(le,w.rect.right);}
     else if(w.rect.left>=split){r=true;rs=Math.min(rs,w.rect.left);}
     else c=true;
    }
    if(l){left++;lt=Math.min(lt,row.bounds.top);lb=Math.max(lb,row.bounds.bottom);}
    if(r){right++;rt=Math.min(rt,row.bounds.top);rb=Math.max(rb,row.bounds.bottom);}
    if(!c&&l&&!r&&split-le>=requiredGap*.35f)soloLeft++;
    if(!c&&!l&&r&&rs-split>=requiredGap*.35f)soloRight++;
    if(l&&r&&!c&&rs-le>=requiredGap&&split-le>=requiredGap*.25&&rs-split>=requiredGap*.25){paired++;margin+=Math.min(rs-split,split-le);}
    else if(c||(l&&r))blocked++;
   }
   float overlap=Math.min(lb,rb)-Math.max(lt,rt);
   boolean staggered=soloLeft>=4&&soloRight>=4&&blocked==0&&overlap>height*4;
   if(left<3||right<3||(paired<2&&!staggered)||overlap<height*1.4f||blocked>Math.max(2,paired/2))continue;
   float score=4*paired+Math.min(left,right)-3*blocked+margin/Math.max(1,paired)-.01f*Math.abs(.5f-split);
   if(score>bestScore){bestScore=score;best=split;}
  }
  return best;
 }
 private static List<Row> readOrder(List<Row> physical,List<String> warnings){
  float split=gutter(physical);
  if(split<0){for(Row r:physical)r.col=0;return physical;}
  ArrayList<Row> result=new ArrayList<>(),left=new ArrayList<>(),right=new ArrayList<>();
  float gap=Math.max(.05f,medianWidth(physical)*2);
  for(Row row:physical){
   Row l=new Row(),r=new Row();boolean spanning=false;
   for(PaperRecognition.Word w:row.words){
    if(w.rect.right<=split)l.add(w);else if(w.rect.left>=split)r.add(w);else spanning=true;
   }
   if(!l.words.isEmpty()&&!r.words.isEmpty()&&r.bounds.left-l.bounds.right<gap)spanning=true;
   if(spanning){result.addAll(left);result.addAll(right);left.clear();right.clear();row.col=-1;result.add(row);}
   else{
    if(!l.words.isEmpty()){l.col=0;left.add(l);}
    if(!r.words.isEmpty()){r.col=1;right.add(r);}
   }
  }
  result.addAll(left);result.addAll(right);
  warnings.add("双栏阅读顺序根据重复栏间空白推断；复杂栏或跨栏段落可人工调整");
  return result;
 }
 private static List<Group> paragraphs(List<Row> lines){
  ArrayList<Group> out=new ArrayList<>();ArrayList<Row> current=new ArrayList<>();
  String previous="";
  for(Row line:lines){
   String key=line.sourceBlock();
   if(!current.isEmpty()&&!key.equals(previous)){
    out.add(paragraph(current));current.clear();
   }
   if(!key.isEmpty())current.add(line);
   previous=key;
  }
  if(!current.isEmpty())out.add(paragraph(current));return out;
 }
 private static Group paragraph(List<Row> lines){
  RectF rect=new RectF(lines.get(0).bounds);List<String> ids=new ArrayList<>();StringBuilder raw=new StringBuilder(),candidate=new StringBuilder();
  for(Row r:lines){
   Group line=r.line();rect.union(r.bounds);ids.addAll(line.wordIds);
   if(raw.length()>0){raw.append('\n');
    // Preserve original hyphen. A line-break-join candidate can be reviewed
    // by the user without silently deleting an actual lexical hyphen.
    if(candidate.length()>0&&candidate.charAt(candidate.length()-1)=='-'&&!line.text.isEmpty()&&Character.isLowerCase(line.text.charAt(0))){}
    else candidate.append(' ');
   }
   raw.append(line.text);candidate.append(line.text);
  }
  Group g=new Group("paragraph",lines.get(0).col,rect,ids,raw.toString(),candidate.toString());
  g.sourceBlock=lines.get(0).sourceBlock();return g;
 }
 /** A line segment, in coordinates of a bounded raster sample. */
 private static final class GridLine {
  final boolean horizontal;int fixed,min,max,thickness=1;
  GridLine(boolean horizontal,int fixed,int min,int max){this.horizontal=horizontal;this.fixed=fixed;this.min=min;this.max=max;}
  boolean crosses(GridLine other){
   GridLine h=horizontal?this:other,v=horizontal?other:this;
   return v.fixed>=h.min-3&&v.fixed<=h.max+3&&h.fixed>=v.min-3&&h.fixed<=v.max+3;
  }
 }
 private static boolean dark(int pixel){
  return ((pixel>>16&255)*30+(pixel>>8&255)*59+(pixel&255)*11)<9000&&(pixel>>>24)>120;
 }
 private static List<GridLine> axis(int[] pixels,int width,int height,boolean horizontal){
  int span=horizontal?width:height,levels=horizontal?height:width;
  int minimum=(int)Math.max(30,span*.12f),maxGap=2;
  List<GridLine> result=new ArrayList<>();
  for(int level=0;level<levels;level++){
   int begin=-1,last=-1;
   for(int pos=0;pos<=span;pos++){
    boolean black=pos<span&&dark(pixels[horizontal?level*width+pos:pos*width+level]);
    if(black){if(begin<0)begin=pos;last=pos;}
    else if(begin>=0&&(pos==span||pos-last>maxGap)){
     if(last-begin>=minimum) {
      GridLine nearby=null;
      for(int i=result.size()-1;i>=0;i--){
       GridLine prev=result.get(i);
       if(level-prev.fixed>prev.thickness/2+4)break;
       int intersection=Math.min(prev.max,last)-Math.max(prev.min,begin);
       if(intersection>.8f*Math.min(prev.max-prev.min,last-begin)){nearby=prev;break;}
      }
      if(nearby==null)result.add(new GridLine(horizontal,level,begin,last));
      else{
       int old=(nearby.thickness+1)/2;
       nearby.thickness++;nearby.fixed=level-nearby.thickness/2;
       nearby.min=Math.min(nearby.min,begin);nearby.max=Math.max(nearby.max,last);
      }
     }
     begin=-1;last=-1;
    }
   }
  }
  return result;
 }
 private static List<Table> detect(Bitmap bitmap,int rotation,List<PaperRecognition.Word> order,List<String> warnings){
  ArrayList<Table> result=new ArrayList<>();
  if(bitmap==null)return result;
  int w=bitmap.getWidth(),h=bitmap.getHeight();
  float factor=Math.min(1,1024f/Math.max(w,h));
  Bitmap small=factor<1?Bitmap.createScaledBitmap(bitmap, Math.max(1,Math.round(w*factor)),Math.max(1,Math.round(h*factor)),true):bitmap;
  try{
   w=small.getWidth();h=small.getHeight();int[] pixels=new int[w*h];small.getPixels(pixels,0,w,0,0,w,h);
   List<GridLine> horizontal=axis(pixels,w,h,true),vertical=axis(pixels,w,h,false);
   if(horizontal.size()>100||vertical.size()>100){warnings.add("线框过于复杂，表格请框选保存原图");return result;}
   Set<GridLine> done=new HashSet<>();
   for(GridLine start:horizontal){
    if(done.contains(start))continue;
    ArrayDeque<GridLine> queue=new ArrayDeque<>();queue.add(start);done.add(start);
    ArrayList<GridLine> hs=new ArrayList<>(),vs=new ArrayList<>();
    while(!queue.isEmpty()){
     GridLine line=queue.remove();
     (line.horizontal?hs:vs).add(line);
     for(GridLine next:line.horizontal?vertical:horizontal)if(!done.contains(next)&&line.crosses(next)){done.add(next);queue.add(next);}
    }
    if(hs.size()<3||vs.size()<3)continue;
    if(hs.size()*vs.size()>225){warnings.add("复杂表格请保留原图");continue;}
    boolean full=true;for(GridLine a:hs)for(GridLine b:vs)if(!a.crosses(b))full=false;
    if(!full){warnings.add("表格缺少完整交线（可能合并单元格），不猜测；保留原图");continue;}
    hs.sort(Comparator.comparingInt(a->a.fixed));vs.sort(Comparator.comparingInt(a->a.fixed));
    boolean spaced=true;
    for(int i=1;i<hs.size();i++)if(hs.get(i).fixed-hs.get(i-1).fixed<8)spaced=false;
    for(int i=1;i<vs.size();i++)if(vs.get(i).fixed-vs.get(i-1).fixed<8)spaced=false;
    if(!spaced){warnings.add("表格线框间隔不明确，请保留原图");continue;}
    ArrayList<RectF> regions=new ArrayList<>();
    for(int r=0;r<hs.size()-1;r++)for(int c=0;c<vs.size()-1;c++){
     RectF display=new RectF(vs.get(c).fixed/(float)w,hs.get(r).fixed/(float)h,vs.get(c+1).fixed/(float)w,hs.get(r+1).fixed/(float)h);
     regions.add(PaperRecognition.toCanonical(display,rotation));
    }
    regions.sort(Comparator.<RectF>comparingDouble(a->a.centerY()).thenComparingDouble(a->a.centerX()));
    int rows=(rotation==90||rotation==270)?vs.size()-1:hs.size()-1;
    int cols=(rotation==90||rotation==270)?hs.size()-1:vs.size()-1;
    RectF bounds=new RectF(regions.get(0));ArrayList<Cell> cells=new ArrayList<>();
    for(int i=0;i<regions.size();i++){
     RectF cell=regions.get(i);bounds.union(cell);
     ArrayList<PaperRecognition.Word> text=new ArrayList<>();
     for(PaperRecognition.Word word:order)if(cell.contains(word.rect.centerX(),word.rect.centerY()))text.add(word);
     cells.add(new Cell(i/cols,i%cols,cell,text));
    }
    result.add(new Table(bounds,rows,cols,cells));
   }
   // Not all tables have visible ruling; this is deliberately not semantic recognition.
   if(result.isEmpty()&&horizontal.size()>=2&&vertical.size()>=2)warnings.add("未验证到完整线框单元格；表格可框选原图人工确认");
   return result;
  }finally{if(small!=bitmap)small.recycle();}
 }
 static Analysis analyze(List<PaperRecognition.Word> words,Bitmap bitmap,int rotation){
  ArrayList<String> warnings=new ArrayList<>();
  List<Row> physical=rows(words),ordered=readOrder(physical,warnings);
  ArrayList<Group> lines=new ArrayList<>();ArrayList<PaperRecognition.Word> reading=new ArrayList<>();
  for(Row row:ordered){lines.add(row.line());reading.addAll(row.words);}
  return new Analysis(reading,lines,paragraphs(ordered),detect(bitmap,rotation,reading,warnings),warnings);
 }
}

