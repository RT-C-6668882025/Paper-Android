package studio.paper.workspace;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.PointF;
import android.os.Looper;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import java.io.File;
import java.io.IOException;
import java.text.Normalizer;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Recognition geometry, not an editor. No operation mutates the source PDF. */
final class PaperRecognition {
 static final class Word {
  final String id,text,engine;
  String sourceBlock="";
  final RectF rect;
  final float confidence;
  final int order;
  final List<PointF> polygon;
  Word(String id,String text,String engine,RectF rect,float confidence,int order){
   this(id,text,engine,rect,confidence,order,Arrays.asList(new PointF(rect.left,rect.top),new PointF(rect.right,rect.top),new PointF(rect.right,rect.bottom),new PointF(rect.left,rect.bottom)));
  }
  Word(String id,String text,String engine,RectF rect,float confidence,int order,List<PointF> points){
   this.id=id; this.text=text; this.engine=engine; this.rect=new RectF(rect);
   this.confidence=confidence; this.order=order;
   ArrayList<PointF> copied=new ArrayList<>();for(PointF point:points)copied.add(new PointF(point.x,point.y));
   polygon=Collections.unmodifiableList(copied);
  }
  boolean needsReview(){return confidence>=0&&confidence<.65f;}
 }
 static final class Page {
  final int index,rotation;
  final float cropX,cropY,cropWidth,cropHeight;
  final List<Word> words;
  final List<String> warnings;
  private final Map<String,String> sourceBlocks=new HashMap<>();
  private void indexSources(){
   for(Word w:words)sourceBlocks.put(w.id,w.sourceBlock);
  }
  String sourceBlock(PaperLayout.Group line){
   String block="";
   for(String id:line.wordIds){
    String next=sourceBlocks.get(id);
    if(next==null||next.isEmpty()||(!block.isEmpty()&&!block.equals(next)))return "";
    block=next;
   }
   return block;
  }
  final List<PaperLayout.Group> lines,paragraphs;
  final List<PaperLayout.Table> tables;
  final float[] ocrTransform;
  final String ocrPreprocess;
  Page(int page,int rotation,float x,float y,float w,float h,List<Word> words,List<String> warnings){
   this.index=page; this.rotation=rotation; cropX=x; cropY=y; cropWidth=w; cropHeight=h;
   this.words=Collections.unmodifiableList(new ArrayList<>(words));
   this.warnings=Collections.unmodifiableList(new ArrayList<>(warnings));
   PaperLayout.Analysis layout=PaperLayout.analyze(words,null,rotation);
   indexSources();lines=layout.lines;paragraphs=layout.paragraphs;tables=layout.tables;
   ocrTransform=new float[]{1,0,0,0,1,0,0,0,1};ocrPreprocess="none";
  }
  Page(int page,int rotation,float x,float y,float w,float h,PaperLayout.Analysis layout,List<String> warnings,float[] transform,String preprocess){
   this.index=page;this.rotation=rotation;cropX=x;cropY=y;cropWidth=w;cropHeight=h;
   List<Word> ordered=new ArrayList<>();
   for(Word word:layout.readingOrder){ordered.add(new Word(word.id,word.text,word.engine,word.rect,word.confidence,ordered.size(),word.polygon));ordered.get(ordered.size()-1).sourceBlock=word.sourceBlock;}
   words=Collections.unmodifiableList(ordered);indexSources();lines=layout.lines;paragraphs=layout.paragraphs;tables=layout.tables;
   ArrayList<String> all=new ArrayList<>(warnings);all.addAll(layout.warnings);
   this.warnings=Collections.unmodifiableList(all);
   ocrTransform=transform.clone();ocrPreprocess=preprocess;
  }
  static String fragmentId(String versionId,int page,Word word){
   return UUID.nameUUIDFromBytes((versionId+":"+page+":"+word.id).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
  }
  String fragmentId(String versionId,Word word){return fragmentId(versionId,index,word);}
  private String fragmentId(String versionId,String raw){
   for(Word word:words)if(word.id.equals(raw))return fragmentId(versionId,word);
   throw new IllegalArgumentException("layout cites missing word");
  }
  private static org.json.JSONArray coords(float... value)throws org.json.JSONException{
   org.json.JSONArray a=new org.json.JSONArray();for(float v:value)a.put(v);return a;
  }
  private static org.json.JSONArray rects(RectF r)throws org.json.JSONException{
   return new org.json.JSONArray().put(coords(r.left,r.top,r.right,r.bottom));
  }
  private org.json.JSONObject entry(String versionId,String kind,RectF r,List<String> ids,String raw,String quality,String fallback,String parent,int ordinal)throws Exception{
   org.json.JSONArray children=new org.json.JSONArray();for(String id:ids)children.put(fragmentId(versionId,id));
   String key=versionId+":"+index+":"+kind+":"+ordinal+":"+r.toString();
   String id=UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
   return new org.json.JSONObject().put("layout_id",id).put("kind",kind).put("parent_id",parent==null?org.json.JSONObject.NULL:parent)
     .put("child_word_ids",children).put("rects",rects(r)).put("raw_text",raw).put("quality",quality).put("fallback",fallback);
  }
  /** Stable, source-scoped references matching persisted fragment IDs. */
  org.json.JSONArray layoutJson(String versionId)throws Exception{
   org.json.JSONArray groups=new org.json.JSONArray();
   org.json.JSONArray warningArray=new org.json.JSONArray();for(String warning:warnings)warningArray.put(warning);
   org.json.JSONObject pageMeta=entry(versionId,"page_metadata",new RectF(0,0,1,1),Collections.emptyList(),"","derived","manual_image",null,0);
   pageMeta.put("rects",new org.json.JSONArray());
   pageMeta.put("metadata",new org.json.JSONObject().put("ocr_transform",coords(ocrTransform)).put("ocr_preprocess",ocrPreprocess).put("warnings",warningArray));
   groups.put(pageMeta);
   int n=0;
   for(PaperLayout.Group g:lines){
    org.json.JSONObject row=entry(versionId,"line",g.rect,g.wordIds,g.text,"geometric","manual_image",null,n++);
    row.put("metadata",new org.json.JSONObject().put("source_block",sourceBlock(g)).put("column",g.column).put("joined_text",g.joinedText));groups.put(row);
   }
   n=0;
   for(PaperLayout.Group g:paragraphs){
    org.json.JSONObject row=entry(versionId,"paragraph",g.rect,g.wordIds,g.text,"geometric","manual_image",null,n++);
    row.put("metadata",new org.json.JSONObject().put("column",g.column).put("joined_text",g.joinedText));groups.put(row);
   }
   n=0;
   for(PaperLayout.Table t:tables){
    ArrayList<String> children=new ArrayList<>();StringBuilder raw=new StringBuilder();
    for(PaperLayout.Cell c:t.cells){children.addAll(c.wordIds);if(raw.length()>0)raw.append('\n');raw.append(c.text);}
    org.json.JSONObject table=entry(versionId,"table",t.rect,children,raw.toString(),"validated_grid","manual_image",null,n++);
    table.put("metadata",new org.json.JSONObject().put("rows",t.rows).put("columns",t.columns));groups.put(table);
    for(PaperLayout.Cell cell:t.cells){
     org.json.JSONObject row=entry(versionId,"cell",cell.rect,cell.wordIds,cell.text,"validated_grid","manual_image",table.getString("layout_id"),n++);
     row.put("metadata",new org.json.JSONObject().put("row",cell.row).put("column",cell.column));groups.put(row);
    }
   }
   n=0;
   for(Word word:words){
    org.json.JSONArray polygon=new org.json.JSONArray();for(PointF p:word.polygon)polygon.put(coords(p.x,p.y));
    org.json.JSONObject row=entry(versionId,"word_geometry",word.rect,Collections.singletonList(word.id),word.text,word.needsReview()?"review":"observed","manual_image",null,n++);
    row.put("metadata",new org.json.JSONObject().put("polygon",polygon).put("engine",word.engine)
      .put("confidence",word.confidence<0?org.json.JSONObject.NULL:word.confidence).put("needs_review",word.needsReview()));
    groups.put(row);
   }
   return groups;
  }
  /** Preserve image-based handwriting/manual region without manufacturing recognized text. */
  ManualRegion manualRegion(Bitmap source,RectF canonical){
   RectF box=clip(canonical);if(box==null)throw new IllegalArgumentException("empty manual region");
   return new ManualRegion(index,box,crop(source,box,rotation));
  }
  /** Coordinates are relative to the unrotated crop box, top-left origin. */
  Word hit(float x,float y){
   Word best=null;
   for(Word w:words){
    if(w.rect.contains(x,y)&&(best==null||area(w.rect)<area(best.rect)))best=w;
   }
   return best;
  }
  List<Word> select(RectF region){
   ArrayList<Word> result=new ArrayList<>();
   for(Word w:words){
    if(region.contains(w.rect.centerX(),w.rect.centerY())||overlap(region,w.rect)>.5f)result.add(w);
   }
   return result;
  }
  /** Lasso in canonical coordinates. Select by center, retaining per-word identity. */
  List<Word> selectPolygon(List<PointF> points){
   if(points==null||points.size()<3)throw new IllegalArgumentException("lasso requires at least three points");
   ArrayList<Word> result=new ArrayList<>();
   for(Word w:words){
    float x=w.rect.centerX(),y=w.rect.centerY();boolean within=false;
    for(int i=0,j=points.size()-1;i<points.size();j=i++){
     PointF a=points.get(i),b=points.get(j);
     if(((a.y>y)!=(b.y>y))&&(x<(b.x-a.x)*(y-a.y)/(b.y-a.y)+a.x))within=!within;
    }
    if(within)result.add(w);
   }
   return result;
  }
  /** Inclusive visual reading-order range, suitable for a long-press selection. */
  List<Word> range(String first,String last){
   int a=-1,b=-1;
   for(int i=0;i<words.size();i++){
    if(words.get(i).id.equals(first))a=i;
    if(words.get(i).id.equals(last))b=i;
   }
   if(a<0||b<0)throw new IllegalArgumentException("unknown selection id");
   return new ArrayList<>(words.subList(Math.min(a,b),Math.max(a,b)+1));
  }
 }
 static final class ManualRegion implements AutoCloseable {
  final int page;
  final RectF rect;
  final Bitmap image;
  // No fabricated OCR text. Caller associates immutable source version and saves human draft separately.
  final String originalText="";
  ManualRegion(int page,RectF rect,Bitmap image){this.page=page;this.rect=new RectF(rect);this.image=image;}
  public void close(){if(!image.isRecycled())image.recycle();}
 }
 private static float area(RectF r){return Math.max(0,r.width())*Math.max(0,r.height());}
 private static float overlap(RectF a,RectF b){
  float i=Math.max(0,Math.min(a.right,b.right)-Math.max(a.left,b.left))*
          Math.max(0,Math.min(a.bottom,b.bottom)-Math.max(a.top,b.top));
  return i/Math.max(1e-8f,Math.min(area(a),area(b)));
 }
 static RectF toDisplay(RectF rect,int rotation){
  switch(norm(rotation)){
   case 90:return new RectF(1-rect.bottom,rect.left,1-rect.top,rect.right);
   case 180:return new RectF(1-rect.right,1-rect.bottom,1-rect.left,1-rect.top);
   case 270:return new RectF(rect.top,1-rect.right,rect.bottom,1-rect.left);
   default:return new RectF(rect);
  }
 }
 static RectF toCanonical(RectF rect,int rotation){return toDisplay(rect,-rotation);}
 private static int norm(int rotation){return (rotation%360+360)%360;}
 private static RectF clip(RectF r) {
  RectF v=new RectF(r);
  if(!v.intersect(0,0,1,1)||area(v)<=0)return null;
  return v;
 }
 /** Extract a user-selected image/figure/table region from a rendered display page. */
 static Bitmap crop(Bitmap rendered,RectF canonical,int pageRotation){
  RectF r=clip(toDisplay(canonical,pageRotation));
  if(r==null)throw new IllegalArgumentException("empty selection region");
  int x=Math.max(0,(int)Math.floor(r.left*rendered.getWidth()));
  int y=Math.max(0,(int)Math.floor(r.top*rendered.getHeight()));
  int right=Math.min(rendered.getWidth(),(int)Math.ceil(r.right*rendered.getWidth()));
  int bottom=Math.min(rendered.getHeight(),(int)Math.ceil(r.bottom*rendered.getHeight()));
  Bitmap cropped=Bitmap.createBitmap(rendered,x,y,right-x,bottom-y);
  // createBitmap may return its input for a whole-page region; manual selection owns its crop.
  return cropped==rendered?rendered.copy(Bitmap.Config.ARGB_8888,false):cropped;
 }
 private static String key(String s){return Normalizer.normalize(s,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).trim();}
 private static boolean han(int cp){return Character.UnicodeScript.of(cp)==Character.UnicodeScript.HAN;}
 private static String id(int index,RectF r,String text){
  // Stable within an immutable source version + page, independently of draw-string grouping.
  return index+":"+Math.round(r.left*100000)+":"+Math.round(r.top*100000)+":"+
   Math.round(r.right*100000)+":"+Math.round(r.bottom*100000)+":"+Integer.toHexString(text.hashCode());
 }
 private static Word make(int page,String text,String engine,RectF r,float confidence,int order){
  RectF clipped=clip(r);
  if(text==null||text.trim().isEmpty()||clipped==null)return null;
  return new Word(id(page,clipped,text),text,engine,clipped,confidence,order);
 }
 private static class Stripper extends PDFTextStripper {
  final List<Word> output=new ArrayList<>();
  final float width,height;
  final int page;
  int paragraph;
  @Override protected void writeParagraphStart()throws IOException{
   super.writeParagraphStart();
   paragraph++;
  }
  void appendWord(Word w){
   if(w==null)return;
   if(paragraph>0)w.sourceBlock="pdf:"+paragraph;
   output.add(w);
  }
  Stripper(int i,float w,float h)throws IOException{
   page=i;width=w;height=h;setStartPage(i+1);setEndPage(i+1);
   setSortByPosition(true);setSuppressDuplicateOverlappingText(true);
  }
  /** PDFBox has already split logical visual words; positions expose crop-adjusted matrices. */
  @Override protected void writeString(String text,List<TextPosition> positions)throws IOException{
   StringBuilder token=new StringBuilder(); RectF box=null;
   for(TextPosition p:positions){
    String u=p.getUnicode();
    if(u==null||u.isEmpty())continue;
    com.tom_roush.pdfbox.util.Matrix m=p.getTextMatrix();
    float x=m.getTranslateX(), y=height-m.getTranslateY();
    float w=Math.max(.1f,p.getWidthDirAdj()),h=Math.max(.1f,p.getHeightDir());
    double a=Math.toRadians(p.getDir());
    float dx=(float)Math.cos(a),dy=-(float)Math.sin(a);
    // Baseline from matrix. Include ascender above and a small descent below baseline.
    float nx=dy,ny=-dx;
    RectF glyph=new RectF(x,y,x,y);
    float[] xs={x+nx*h,x+dx*w+nx*h,x-nx*h*.2f,x+dx*w-nx*h*.2f};
    float[] ys={y+ny*h,y+dy*w+ny*h,y-ny*h*.2f,y+dy*w-ny*h*.2f};
    for(int j=0;j<4;j++){glyph.left=Math.min(glyph.left,xs[j]);glyph.right=Math.max(glyph.right,xs[j]);glyph.top=Math.min(glyph.top,ys[j]);glyph.bottom=Math.max(glyph.bottom,ys[j]);}
    glyph.set(glyph.left/width,glyph.top/height,glyph.right/width,glyph.bottom/height);
    if(u.trim().isEmpty()){emit(token,box);box=null;continue;}
    if(han(u.codePointAt(0))){
     emit(token,box); box=null;
     Word word=make(page,u,"pdfbox-2.0.27.0",glyph,-1,output.size());
     appendWord(word);continue;
    }
    if(box==null)box=new RectF(glyph);else box.union(glyph);
    token.append(u);
   }
   emit(token,box);
  }
  private void emit(StringBuilder token,RectF box){
   if(box!=null&&token.length()>0){
    Word v=make(page,token.toString(),"pdfbox-2.0.27.0",box,-1,output.size());
    appendWord(v);
   }
   token.setLength(0);
  }
 }
 private static boolean mostlySame(String a,String b){
  String x=key(a), y=key(b);
  if(x.equals(y))return true;
  if(x.length()<4||y.length()<4)return false;
  if(Math.abs(x.length()-y.length())>1)return false;
  int[] prev=new int[y.length()+1];for(int i=0;i<prev.length;i++)prev[i]=i;
  for(int i=1;i<=x.length();i++){
   int[] d=new int[y.length()+1];d[0]=i;
   for(int j=1;j<d.length;j++)d[j]=Math.min(Math.min(d[j-1]+1,prev[j]+1),prev[j-1]+(x.charAt(i-1)==y.charAt(j-1)?0:1));
   prev=d;
  }
  return prev[y.length()]<=1;
 }
 private static void merge(List<Word> into,List<Word> from){merge(into,from,null);}
 private static void merge(List<Word> into,List<Word> from,List<String> warnings){
  for(Word candidate:from) {
   boolean duplicate=false;float covered=0;
   for(Word existing:into){
    float o=overlap(existing.rect,candidate.rect);
    float i=Math.max(0,Math.min(existing.rect.right,candidate.rect.right)-Math.max(existing.rect.left,candidate.rect.left))*Math.max(0,Math.min(existing.rect.bottom,candidate.rect.bottom)-Math.max(existing.rect.top,candidate.rect.top));
    covered+=i/Math.max(1e-8f,area(candidate.rect));
    if((o>.3f&&mostlySame(existing.text,candidate.text))||
        // A conflicting OCR candidate occupying the same word region is not a second word.
        (o>.7f&&existing.rect.contains(candidate.rect.centerX(),candidate.rect.centerY())&&
                   candidate.rect.contains(existing.rect.centerX(),existing.rect.centerY()))){
     if(warnings!=null&&!mostlySame(existing.text,candidate.text))warnings.add("原文文字层与 OCR 位置重叠但文字不同，请人工校对: "+existing.id);
     duplicate=true;break;
    }
   }
   if(!duplicate&&covered>.8f){if(warnings!=null)warnings.add("文字层已覆盖 OCR 区域，可能分词方式不同，请核对原图");duplicate=true;}
   if(!duplicate)into.add(candidate);
  }
 }
 private static List<Word> recognize(TextRecognizer recognizer,PaperImage input,int page,int rotation,int extraRotation,String name)throws Exception {
  Bitmap bmp=input.bitmap;
  // Own a distinct bitmap for ML Kit. On interruption/timeout asynchronous ML Kit
  // may still be reading it; release only after the task itself completes.
  Bitmap rotated;
  if(extraRotation!=0){
   Matrix m=new Matrix();m.postRotate(extraRotation);
   rotated=Bitmap.createBitmap(bmp,0,0,bmp.getWidth(),bmp.getHeight(),m,true);
  }else rotated=bmp.copy(Bitmap.Config.ARGB_8888,false);
  if(rotated==null)throw new IOException("OCR bitmap allocation failed");
  com.google.android.gms.tasks.Task<Text> task=null;
  try{
   task=recognizer.process(InputImage.fromBitmap(rotated,0));
   Text result=Tasks.await(task,45,TimeUnit.SECONDS);
   ArrayList<Word> out=new ArrayList<>();
   int number=0;
   for(Text.TextBlock block:result.getTextBlocks()){
    int start=out.size();
    for(Text.Line line:block.getLines())for(Text.Element e:line.getElements()){
    // Use model-provided symbol regions for Han where possible; do not guess equal-width boxes.
    if(!e.getSymbols().isEmpty()&&han(e.getText().isEmpty()?0:e.getText().codePointAt(0))){
     for(Text.Symbol s:e.getSymbols())addOcr(out,s.getText(),s.getBoundingBox(),s.getCornerPoints(),s.getConfidence(),rotated,input,page,rotation,extraRotation,name);
    }else addOcr(out,e.getText(),e.getBoundingBox(),e.getCornerPoints(),e.getConfidence(),rotated,input,page,rotation,extraRotation,name);
   }
    String key=name+":"+extraRotation+":"+(++number);
    for(int i=start;i<out.size();i++)out.get(i).sourceBlock=key;
   }
   return out;
  }finally{
   if(rotated!=bmp){
    final Bitmap release=rotated;
    if(task!=null&&!task.isComplete())task.addOnCompleteListener(Runnable::run,t->release.recycle());
    else release.recycle();
   }
  }
 }
 private static void addOcr(List<Word> out,String text,Rect bounds,android.graphics.Point[] corners,float conf,Bitmap bmp,PaperImage input,int page,int rotation,int extraRotation,String name){
  if(bounds==null)return;
  float w=bmp.getWidth(),h=bmp.getHeight();
  ArrayList<PointF> polygon=new ArrayList<>();
  android.graphics.Point[] points=corners!=null&&corners.length>=3?corners:new android.graphics.Point[]{
    new android.graphics.Point(bounds.left,bounds.top),new android.graphics.Point(bounds.right,bounds.top),
    new android.graphics.Point(bounds.right,bounds.bottom),new android.graphics.Point(bounds.left,bounds.bottom)};
  RectF r=new RectF();
  for(android.graphics.Point corner:points){
   RectF p=new RectF(corner.x/w,corner.y/h,corner.x/w,corner.y/h);
   p=toCanonical(p,extraRotation);
   PointF mapped=input.map(p.left,p.top);
   if(!Float.isFinite(mapped.x)||!Float.isFinite(mapped.y))return;
   p=toCanonical(new RectF(mapped.x,mapped.y,mapped.x,mapped.y),rotation);
   PointF q=new PointF(Math.max(0,Math.min(1,p.left)),Math.max(0,Math.min(1,p.top)));
   if(polygon.isEmpty())r.set(q.x,q.y,q.x,q.y);else{r.left=Math.min(r.left,q.x);r.top=Math.min(r.top,q.y);r.right=Math.max(r.right,q.x);r.bottom=Math.max(r.bottom,q.y);}
   polygon.add(q);
  }
  Word value=make(page,text,name,r,conf,out.size());
  if(value==null)return;
  value=new Word(value.id,value.text,value.engine,value.rect,value.confidence,value.order,polygon);
  out.add(value);
 }
 private static double quality(List<Word> list){
  double score=0;
  for(Word w:list)score+=Math.min(12,w.text.length())*Math.max(.15,w.confidence);
  return score;
 }
 /** Must be called on a worker thread; rendered is borrowed and never recycled. */
 static Page read(File pdf,int index,Bitmap rendered,boolean hybrid)throws IOException {
  if(index<0)throw new IllegalArgumentException("negative page");
  final List<Word> result=new ArrayList<>(); final List<String> warnings=new ArrayList<>();
  int rotation;float x,y,w,h;
  try(PDDocument doc=PDDocument.load(pdf)){
   PDPage p=doc.getPage(index); rotation=norm(p.getRotation());
   x=p.getCropBox().getLowerLeftX();y=p.getCropBox().getLowerLeftY();
   w=p.getCropBox().getWidth();h=p.getCropBox().getHeight();
   if(!(w>0&&h>0))throw new IOException("empty crop box");
   if(!doc.getCurrentAccessPermission().canExtractContent())throw new IOException("PDF text extraction not authorized");
   Stripper stripper=new Stripper(index,w,h);
   stripper.getText(doc);merge(result,stripper.output);
  }
  if(hybrid&&rendered==null)throw new IllegalArgumentException("hybrid recognition requires rendered page");
  float[] transform={1,0,0,0,1,0,0,0,1};String preprocess="none";
  if(hybrid){
   if(Looper.myLooper()==Looper.getMainLooper())throw new IllegalStateException("OCR must run on background thread");
   TextRecognizer latin=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
   TextRecognizer chinese=TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
   try(PaperImage direct=PaperImage.raw(rendered)){
    List<Word> best=recognizeOrientations(latin,chinese,direct,index,rotation,warnings);
    preprocess=direct.note;
    if(Thread.currentThread().isInterrupted())throw new IOException("recognition cancelled");
    try(PaperImage alt=PaperImage.alternate(rendered)){
     if(alt!=null){
      List<Word> candidate=recognizeOrientations(latin,chinese,alt,index,rotation,warnings);
      double rawScore=quality(best),newScore=quality(candidate);
      if(newScore>Math.max(rawScore*1.08,rawScore+1)){
       best=candidate;transform=alt.transform();preprocess=alt.note;
       warnings.add("已采用"+(alt.perspective?"可验证页面四边形纠偏":"局部阴影归一化")+"，OCR 区域已映射原图；低置信内容仍需人工确认");
      }else warnings.add("备用图像预处理未改进 OCR 质量判据，保留直接识别");
     }
    }catch(OutOfMemoryError e){warnings.add("图像预处理内存不足，保留直接识别");}
    merge(result,best,warnings);
   }finally{latin.close();chinese.close();}
  }
  if(result.isEmpty())warnings.add("未识别到文字；可框选原图并人工校对");
  int low=0;for(Word v:result)if(v.needsReview())low++;
  if(low>0)warnings.add(low+" 个 OCR 词置信度较低，请对照原图校对");
  PaperLayout.Analysis layout=PaperLayout.analyze(result,rendered,rotation);
  return new Page(index,rotation,x,y,w,h,layout,warnings,transform,preprocess);
 }
 private static List<Word> recognizeOrientations(TextRecognizer latin,TextRecognizer chinese,PaperImage image,int index,int rotation,List<String> warnings)throws IOException{
  List<Word> best=Collections.emptyList();double bestScore=-1;
  int preferred=image.perspective?0:norm(-rotation);
  LinkedHashSet<Integer> orientations=new LinkedHashSet<>(Arrays.asList(preferred,0,90,180,270));
  int attempts=0;
  for(int extra:orientations){
   if(Thread.currentThread().isInterrupted())throw new IOException("recognition cancelled");
   if(attempts>=2&&quality(best)>=18)break;
   if(attempts>0&&preferred==0&&quality(best)>=18)break;
   attempts++;
   ArrayList<Word> candidate=new ArrayList<>();
   try{
    merge(candidate,recognize(chinese,image,index,rotation,extra,"mlkit-chinese-16.0.1"));
    merge(candidate,recognize(latin,image,index,rotation,extra,"mlkit-latin-16.0.1"));
   }catch(InterruptedException error){Thread.currentThread().interrupt();throw new IOException("recognition cancelled",error);}
   catch(Exception error){warnings.add("OCR unavailable for rotation "+extra+": "+error.getClass().getSimpleName());}
   double score=quality(candidate);
   if(score>bestScore){bestScore=score;best=candidate;}
  }
  return best;
 }
 private static void sortReadingOrder(List<Word> words){
  ArrayList<Word> left=new ArrayList<>(),right=new ArrayList<>(),middle=new ArrayList<>();
  for(Word v:words){
   if(v.rect.right<=.47f)left.add(v);else if(v.rect.left>=.53f)right.add(v);else middle.add(v);
  }
  boolean columns=left.size()>=4&&right.size()>=4&&middle.size()<=1&&
   Math.abs(minTop(left)-minTop(right))<.16f&&Math.abs(maxBottom(left)-maxBottom(right))<.25f;
  if(columns&&middle.size()==1 && middle.get(0).rect.bottom>Math.min(minTop(left),minTop(right)))columns=false;
  if(columns){sortRows(left);sortRows(right);words.clear();words.addAll(middle);words.addAll(left);words.addAll(right);}
  else sortRows(words);
 }
 private static float minTop(List<Word> l){float n=1;for(Word w:l)n=Math.min(n,w.rect.top);return n;}
 private static float maxBottom(List<Word> l){float n=0;for(Word w:l)n=Math.max(n,w.rect.bottom);return n;}
 private static void sortRows(List<Word> words){
  Collections.sort(words,Comparator.comparingDouble(v->v.rect.centerY()));
  ArrayList<Word> ordered=new ArrayList<>();ArrayList<Word> line=new ArrayList<>();
  float previous=0, lineHeight=0;
  for(Word w:words){
   if(!line.isEmpty() && Math.abs(w.rect.centerY()-previous)>Math.max(lineHeight,w.rect.height())*.6f){
    Collections.sort(line,Comparator.comparingDouble(v->v.rect.left));ordered.addAll(line);line.clear();lineHeight=0;
   }
   if(line.isEmpty())previous=w.rect.centerY();
   lineHeight=Math.max(lineHeight,w.rect.height());line.add(w);
  }
  Collections.sort(line,Comparator.comparingDouble(v->v.rect.left));ordered.addAll(line);
  words.clear();words.addAll(ordered);
 }
}
