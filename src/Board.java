package studio.paper.workspace;
import android.graphics.*;
import android.view.*;
import java.util.*;
import java.io.*;
import org.json.*;
import com.tom_roush.pdfbox.text.*;
import com.tom_roush.pdfbox.pdmodel.*;

final class Board extends View {
 final Home h;
 Bitmap paper;
 final Paint paint=new Paint(3);
 final RectF page=new RectF(),selected=new RectF();
 float zoom=1,offsetX,offsetY,s,downX,downY,lastX,lastY,startScale,startDistance;
 boolean moving,resize,multi,pen; RectF intakeDrag; final ArrayList<PointF> intakePoints=new ArrayList<>(); boolean intakeLong;
 String text;
 Bitmap photo;
 float x=.12f,y=.32f,size=1;
 int color=0xff151820;
 final List<Path> strokes=new ArrayList<>(),undone=new ArrayList<>();
 final List<Integer> colors=new ArrayList<>(),oldColors=new ArrayList<>();
 final List<Float> widths=new ArrayList<>(),oldWidths=new ArrayList<>();
 List<Hit> hits=Collections.emptyList();
 final ScaleGestureDetector pinch;
 final GestureDetector gesture;
 final GestureDetector.SimpleOnGestureListener gestures;
 float lensX,lensY;
 void lens(Canvas c){
  if(!h.intake.enabled||h.intake.span.isEmpty()||(!intakeLong&&h.intake.handle==0))return;
  float w=Math.min(h.dp(168),getWidth()-h.dp(16)),a=h.dp(60),r=h.dp(18);
  float x=Math.max(w/2+6,Math.min(getWidth()-w/2-6,lensX));
  float y=lensY<h.dp(108)?lensY+h.dp(72):lensY-h.dp(72);
  RectF box=new RectF(x-w/2,y-a/2,x+w/2,y+a/2);
  Paint p=new Paint(3);p.setColor(0x24000000);c.drawRoundRect(box.left-3,box.top-2,box.right+3,box.bottom+5,r,r,p);
  Path clip=new Path();clip.addRoundRect(box,r,r,Path.Direction.CW);c.save();c.clipPath(clip);c.drawColor(Color.WHITE);
  c.save();c.translate(x,y);c.scale(1.85f,1.85f);c.translate(-lensX,-lensY);
  p.setColor(Color.WHITE);c.drawBitmap(paper,null,page,p);
  p.setColor(0x443788ff);
  for(PaperRecognition.Word word:h.intake.span){
   RectF t=h.intake.display(word.rect);
   c.drawRect(page.left+t.left*page.width(),page.top+t.top*page.height(),page.left+t.right*page.width(),page.top+t.bottom*page.height(),p);
  }
  c.restore();p.setColor(0xff007aff);p.setStrokeWidth(h.dp(1));c.drawLine(x,y-a*.32f,x,y+a*.32f,p);c.restore();
  p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(h.dp(1));p.setColor(0xffbbc9da);c.drawRoundRect(box,r,r,p);
 }
 Board(Home a){
  super(a);h=a;setContentDescription("PDF 页面，双击缩放，左右滑动翻页");setClickable(true);
  pinch=new ScaleGestureDetector(a,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
   public boolean onScale(ScaleGestureDetector d){scaleAt(d.getFocusX(),d.getFocusY(),zoom*d.getScaleFactor());return true;}
  });pinch.setQuickScaleEnabled(false);
  gestures=new GestureDetector.SimpleOnGestureListener(){
   public boolean onDown(MotionEvent e){return true;}
   public void onLongPress(MotionEvent e){
    if(!h.editing&&!h.intake.enabled&&!multi){menu(e.getX(),e.getY());return;}
    if(!h.editing&&h.intake.enabled&&page.contains(e.getX(),e.getY())){performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);h.intake.resetSpan();intakeLong=true;float x=(e.getX()-page.left)/page.width(),y=(e.getY()-page.top)/page.height();intakeDrag=new RectF(x,y,x,y);intakePoints.clear();intakePoints.add(new PointF(x,y));if(h.intake.selectionMode==0)h.intake.range(x,y,x,y);invalidate();}}
   public boolean onDoubleTap(MotionEvent e){if(!h.editing)scaleAt(e.getX(),e.getY(),zoom>1?1:2.25f);return true;}
   public boolean onSingleTapUp(MotionEvent e){if(h.intake.enabled&&!multi&&!h.editing&&h.board==Board.this)tap(e.getX(),e.getY());return true;}
   public boolean onSingleTapConfirmed(MotionEvent e){
    if(!h.intake.enabled&&!h.editing&&!multi&&h.board==Board.this)tap(e.getX(),e.getY());return true;
   }
  };
  gesture=new GestureDetector(a,gestures);
 }
 void scaleAt(float fx,float fy,float z){
  float next=Math.max(1,Math.min(6,z)),f=next/zoom;
  offsetX=(offsetX+getWidth()/2f-fx)*f+fx-getWidth()/2f;
  offsetY=(offsetY+getHeight()/2f-fy)*f+fy-getHeight()/2f;zoom=next;invalidate();
 }
 static float clamp(float v,float m){return Math.min(m,Math.max(-m,v));}
 void layoutPage(){
  s=Math.max(.001f,Math.min((getWidth()-h.dp(20))/(float)paper.getWidth(),(getHeight()-h.dp(12))/(float)paper.getHeight())*zoom);
  float w=paper.getWidth()*s,a=paper.getHeight()*s;
  offsetX=clamp(offsetX,Math.max(0,(w-getWidth())/2+h.dp(10)));offsetY=clamp(offsetY,Math.max(0,(a-getHeight())/2+h.dp(6)));
  page.set((getWidth()-w)/2+offsetX,(getHeight()-a)/2+offsetY,(getWidth()+w)/2+offsetX,(getHeight()+a)/2+offsetY);
 }
 String markId(Hit hit){
  if(hit.mark==null)hit.mark=WordTools.key(h,h.page)+":"+hit.id+":"+java.util.Objects.hashCode(hit.value);
  return hit.mark;
 }
 void menu(float x,float y){
  float u=(x-page.left)/page.width(),v=(y-page.top)/page.height();
  for(Hit hit:hits)if(hit.r.contains(u,v)){
   performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
   int rev=h.version;
   WordTools.popup(h,this,x,y,hit.value,hit.layer?null:markId(hit),()->{if(rev==h.version)h.pickHit(hit);},h::layers);return;
  }
  h.msg("未找到文字，扫描件请先开启识别");
 }
 void tap(float px,float py){
  if(paper==null)return;
  float u=(px-page.left)/page.width(),v=(py-page.top)/page.height();
  if(h.intake.enabled){if(page.contains(px,py))h.intake.hit(u,v);return;}
  if(h.select){
   Hit best=null;float dist=Float.MAX_VALUE;
   for(Hit hit:hits){
    if(!hit.layer&&!h.select)continue;
    RectF rect=new RectF(hit.r);rect.inset(-h.dp(7)/page.width(),-h.dp(7)/page.height());
    if(rect.contains(u,v)){
     if(hit.layer){best=hit;break;}
     float d=Math.abs(hit.r.centerY()-v)+Math.abs(hit.r.centerX()-u)*.02f;
     if(d<dist){dist=d;best=hit;}
    }
   }
   if(best!=null){
    if(best.layer){Hit chosen=best;int rev=h.version;WordTools.popup(h,this,px,py,chosen.value,null,()->{if(rev==h.version)h.pickHit(chosen);},h::layers);}
    else h.pickHit(best);
   }else if(!h.select)h.toggleBars();else h.msg("这里没有可识别的对象，可用「文字」添加内容");
  }else h.toggleBars();
 }
 void setPage(Bitmap b){paper=b;invalidate();}
 int W(){return paper.getWidth();}
 int H(){return paper.getHeight();}
 void paintLayer(Canvas c){
  paint.setStyle(Paint.Style.FILL);paint.setColor(color);paint.setAlpha(255);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
  if(pen){
   paint.setStyle(Paint.Style.STROKE);
   for(int i=0;i<strokes.size();i++){paint.setColor(colors.get(i));paint.setStrokeWidth(widths.get(i));c.drawPath(strokes.get(i),paint);}
   return;
  }
  float w,a,baseline=0;
  if(photo!=null){w=W()*.38f*size;a=w*photo.getHeight()/photo.getWidth();}
  else{
   paint.setTextSize(W()*.03f*size);w=Math.max(8,paint.measureText(text));a=paint.descent()-paint.ascent();baseline=-paint.ascent();
  }
  float left=Math.max(0,Math.min(W()-w,x*W())),top=Math.max(0,Math.min(H()-a,y*H()-baseline));
  x=left/W();y=(top+baseline)/H();selected.set(left,top,left+w,top+a);
  if(photo!=null)c.drawBitmap(photo,null,selected,paint);else c.drawText(text,left,top+baseline,paint);
 }
 void drawSelection(Canvas c){
  float r=h.dp(5)/s;
  paint.setColor(h.blue());paint.setStrokeWidth(h.dp(2)/s);paint.setStyle(Paint.Style.STROKE);
  RectF box=new RectF(selected);box.inset(-r,-r);c.drawRoundRect(box,r,r,paint);
  paint.setStyle(Paint.Style.FILL);
  for(int i=0;i<4;i++){
   float a=i%2==0?box.left:box.right,b=i<2?box.top:box.bottom;
   paint.setColor(h.blue());c.drawCircle(a,b,i==3?r*1.65f:r,paint);paint.setColor(Color.WHITE);c.drawCircle(a,b,i==3?r:r*.56f,paint);
  }
 }
 protected void onDraw(Canvas c){
  if(paper==null)return;
  layoutPage();paint.setStyle(Paint.Style.FILL);paint.setColor(0x11000000);
  for(int i=1;i<=3;i++)c.drawRoundRect(page.left-i,page.top,page.right+i,page.bottom+2*i,3,3,paint);
  paint.setColor(Color.WHITE);paint.setColorFilter(h.editing?null:Reading.filter(h));c.drawBitmap(paper,null,page,paint);paint.setColorFilter(null);
  if(!h.editing&&h.intake.ink!=null&&h.intake.original!=null&&h.intake.original.equals(h.copy))h.intake.ink.draw(c,page,h.intake.rotation);
  c.save();c.translate(page.left,page.top);c.scale(s,s);
  if(!h.editing)for(Hit hit:hits)if(!hit.layer){
   String id=markId(hit);
   if(h.prefs.getBoolean(id,false)||!h.prefs.getString(id+":note","").isEmpty()){
    paint.setColor(h.prefs.getBoolean(id,false)?0x66ffca28:0x5549a4ff);
    c.drawRect(hit.r.left*W(),hit.r.top*H(),hit.r.right*W(),hit.r.bottom*H(),paint);
   }
  }
  if(!h.editing&&h.select){
   for(Hit hit:hits){
    RectF b=new RectF(hit.r.left*W(),hit.r.top*H(),hit.r.right*W(),hit.r.bottom*H());
    paint.setColor(0x190077ff);c.drawRoundRect(b,6,6,paint);
    paint.setColor(0x990077ff);paint.setStrokeWidth(h.dp(1)/s);c.drawLine(b.left,b.bottom,b.right,b.bottom,paint);
   }
  }
  h.intake.draw(c,this);
  if(h.editing){
   c.save();c.clipRect(0,0,W(),H());paintLayer(c);c.restore();if(!pen)drawSelection(c);
  }
  c.restore();if(!h.editing)lens(c);
 }
 boolean strokeHistory(boolean forward){
  List<Path> from=forward?undone:strokes;if(from.isEmpty())return false;
  int i=from.size()-1;(forward?strokes:undone).add(from.remove(i));
  (forward?colors:oldColors).add((forward?oldColors:colors).remove(i));
  (forward?widths:oldWidths).add((forward?oldWidths:widths).remove(i));invalidate();return true;
 }
 void finish(){
  if(pen&&strokes.isEmpty()){h.leave();return;}
  if(!pen&&(selected.width()>W()+1||selected.height()>H()+1)){h.msg("内容超出页面，请缩小或缩短文字");return;}
  // PDFBox also allocates RGB and alpha buffers. Scale only the overlay,
  // keeping the reader and OCR input at their original resolution.
  int edge=Math.min(2048,(int)Math.sqrt(Runtime.getRuntime().maxMemory()/48L));
  float scale=Math.min(1f,(float)edge/Math.max(W(),H()));
  Bitmap layer=Bitmap.createBitmap(Math.max(1,Math.round(W()*scale)),Math.max(1,Math.round(H()*scale)),Bitmap.Config.ARGB_8888);
  Canvas output=new Canvas(layer);
  output.scale((float)layer.getWidth()/W(),(float)layer.getHeight()/H());
  paintLayer(output);
  File base=h.background;int rgba=color;
  h.change((f,p,out)->{try{Engine.overlay(base,p,layer,out,new JSONObject().put("kind",pen?"ink":text!=null?"text":"image").put("text",text).put("x",x).put("y",y).put("size",size).put("color",rgba).put("w",selected.width()/W()).put("h",selected.height()/H()).toString(),photo);}finally{layer.recycle();}});
 }
 public boolean performClick(){super.performClick();return true;}
 public boolean onTouchEvent(MotionEvent e){
  if(paper==null||h.busy)return true;
  if(!h.editing&&h.intake.inkActive&&h.intake.ink!=null){
   try{if(h.intake.ink.handle(e,page,h.intake.rotation)){invalidate();return true;}}
   catch(Exception failure){h.msg("笔迹保存失败，请重新加载原件");h.intake.inkActive=false;h.intake.loadInk();invalidate();return true;}
  }
  int k=e.getActionMasked();float px=e.getX(),py=e.getY();
  float u=(px-page.left)/s,v=(py-page.top)/s;
  if(k==0){intakeLong=false;intakeDrag=null;intakePoints.clear();multi=false;moving=false;downX=lastX=px;downY=lastY=py;}
  if(k==5||k==1||k==3){animate().translationX(0).setDuration(115).start();}
  if(k==5){h.intake.hideBubble();
   intakeLong=false;intakeDrag=null;invalidate();
   if(pen&&!multi&&!strokes.isEmpty()&&strokeActive)strokeHistory(false);
   multi=true;strokeActive=false;
  }
  lensX=px;lensY=py;
  if(k==0)gesture.setOnDoubleTapListener(h.intake.enabled?null:gestures);
  if(h.intake.enabled&&k==2&&h.intake.hasSelection())h.intake.hideBubble();
  if(h.intake.adjust(e,this))return true;
  pinch.onTouchEvent(e);
  if(!h.editing)gesture.onTouchEvent(e);
  if(multi||pinch.isInProgress()){if(k==1&&h.intake.hasSelection())post(()->h.intake.floatMenu());return true;}
  if(h.intake.enabled&&intakeLong){
   if(k==2||k==1){
    float ax=Math.max(0,Math.min(1,(downX-page.left)/page.width())),ay=Math.max(0,Math.min(1,(downY-page.top)/page.height()));
    float bx=Math.max(0,Math.min(1,(px-page.left)/page.width())),by=Math.max(0,Math.min(1,(py-page.top)/page.height()));
    intakePoints.add(new PointF(bx,by));intakeDrag=new RectF(Math.min(ax,bx),Math.min(ay,by),Math.max(ax,bx),Math.max(ay,by));
    if(h.intake.selectionMode==2)for(PointF p:intakePoints){intakeDrag.union(p.x,p.y);}
    if(h.intake.selectionMode==0)h.intake.range(ax,ay,bx,by);
    if(k==1){if(!h.intake.span.isEmpty())h.intake.bar();else if(intakeDrag.width()>.006f||intakeDrag.height()>.006f)h.intake.dragSelect(intakeDrag,new ArrayList<>(intakePoints));intakeLong=false;intakeDrag=null;intakePoints.clear();}
   }else if(k==3){intakeLong=false;intakeDrag=null;}
   invalidate();return true;
  }
  if(k==0){
   if(pen){
    strokeActive=page.contains(px,py);if(!strokeActive)return true;
    Path path=new Path();path.moveTo(u,v);path.lineTo(u+.1f,v);strokes.add(path);
    colors.add(color);widths.add(W()*(Color.alpha(color)<255?.025f:.0035f));undone.clear();oldColors.clear();oldWidths.clear();h.historyStyle();
   }else if(h.editing){
    float radius=h.dp(24)/s;
    resize=Math.hypot(u-selected.right-h.dp(5)/s,v-selected.bottom-h.dp(5)/s)<radius && (u>selected.centerX()||v>selected.bottom);
    RectF zone=new RectF(selected);zone.inset(-radius*.65f,-radius*.65f);
    moving=zone.contains(u,v)||resize;
    startScale=size;startDistance=Math.max(radius,(float)Math.hypot(u-selected.left,v-selected.top));
   }
  }else if(k==2){
   if(pen&&strokeActive){Path stroke=strokes.get(strokes.size()-1);for(int i=0;i<e.getHistorySize();i++)stroke.lineTo((e.getHistoricalX(i)-page.left)/s,(e.getHistoricalY(i)-page.top)/s);stroke.lineTo(u,v);}
   else if(h.editing&&moving){
    if(resize)size=Math.max(.2f,Math.min(3f,startScale*(float)Math.hypot(u-selected.left,v-selected.top)/startDistance));
    else{x+=(px-lastX)/page.width();y+=(py-lastY)/page.height();}
   }else if(!h.editing&&!h.intake.enabled&&zoom<=1.01f&&h.motion()&&Math.abs(px-downX)>Math.abs(py-downY)*1.4f){animate().cancel();setTranslationX(Math.max(-h.dp(50),Math.min(h.dp(50),(px-downX)*.36f)));}
   else if(zoom>1){offsetX+=px-lastX;offsetY+=py-lastY;}
   lastX=px;lastY=py;
  }else if(k==1){
   strokeActive=false;
   if(!h.editing&&zoom<=1.01f&&Math.abs(px-downX)>h.dp(60)&&Math.abs(px-downX)>Math.abs(py-downY)*1.4f)h.turn(px<downX?1:-1);
   if(h.editing&&!pen&&text!=null&&moving&&!resize&&Math.hypot(px-downX,py-downY)<h.dp(6))h.retype();
  }
  invalidate();return true;
 }
 boolean strokeActive;
 static class Hit{
  RectF r;int id;boolean layer;String value,mark;JSONObject meta;
  final ArrayList<Integer> runIds=new ArrayList<>();final ArrayList<String> runTexts=new ArrayList<>();float baseline,spaceWidth;boolean horizontal;
  Hit(RectF r,int id,String value,JSONObject meta){this.r=r;this.id=id;this.value=value;this.meta=meta;layer=meta!=null;if(!layer){runIds.add(id);runTexts.add(value);}}
  int[] ids(){int[] out=new int[runIds.size()];for(int i=0;i<out.length;i++)out[i]=runIds.get(i);return out;}
  boolean joins(Hit b){
   if(layer||b.layer||!horizontal||!b.horizontal||runIds.get(runIds.size()-1)+1!=b.id)return false;
   float maxH=Math.max(r.height(),b.r.height()),minH=Math.min(r.height(),b.r.height()),gap=b.r.left-r.right;
   return minH>0&&minH/maxH>.83f&&Math.abs(baseline-b.baseline)<maxH*.16f&&gap>=-Math.max(spaceWidth,b.spaceWidth)*.3f&&gap<=Math.max(spaceWidth,b.spaceWidth)*1.6f&&b.r.right>r.right;
  }
  void append(Hit b){
   float gap=b.r.left-r.right;boolean spaced=!value.isEmpty()&&!b.value.isEmpty()&&!Character.isWhitespace(value.charAt(value.length()-1))&&!Character.isWhitespace(b.value.charAt(0));
   if(spaced&&gap>Math.max(spaceWidth,b.spaceWidth)*.45f)value+=" ";value+=b.value;r.union(b.r);runIds.addAll(b.runIds);runTexts.addAll(b.runTexts);
  }
 }
 static List<Hit> index(File f,int pg,int w,int height){
  List<Hit> groups=new ArrayList<>();for(Hit hit:indexRuns(f,pg,w,height)){
   Hit prev=groups.isEmpty()?null:groups.get(groups.size()-1);if(prev!=null&&prev.joins(hit))prev.append(hit);else groups.add(hit);
  }
  groups.removeIf(h->!h.layer&&h.value.trim().isEmpty());return groups;
 }
 static List<Hit> indexRuns(File f,int pg,int w,int height){
  List<Hit> out=new ArrayList<>();
  try{
   JSONArray layers=Engine.layers(f,pg);
   for(int i=layers.length()-1;i>=0;i--){
    JSONObject m=layers.getJSONObject(i);if("ink".equals(m.optString("kind")))continue;
    float x=(float)m.optDouble("x",0),y=(float)m.optDouble("y",0),scale=(float)m.optDouble("size",1);
    boolean txt=m.has("text");float bw=(float)m.optDouble("w",.38*scale),bh=(float)m.optDouble("h",txt?.04*scale:.22*scale);
    if(txt)y-=.028f*scale*w/height;
    out.add(new Hit(new RectF(x,y,x+bw,y+bh),i,txt?m.getString("text"):null,m));
   }
   List<String> runs=Engine.text(f,pg,-1,null,null);
   if(runs.isEmpty())return out;
   try(PDDocument doc=PDDocument.load(f)){
    if(doc.getPage(pg).getRotation()!=0)return out;
    StringBuilder glyphs=new StringBuilder();List<RectF> bounds=new ArrayList<>();List<Float> baselines=new ArrayList<>(),spaces=new ArrayList<>();List<Boolean> directions=new ArrayList<>();
    PDFTextStripper tracker=new PDFTextStripper(){
     protected void processTextPosition(TextPosition t){
      String str=t.getUnicode();if(str==null||str.length()==0||glyphs.length()>60000)return;
      float x=t.getX(),y=t.getY(),a=Math.max(t.getHeight(),t.getFontSizeInPt()*.75f);
      RectF b=new RectF(x/t.getPageWidth(),(y-a)/t.getPageHeight(),(x+t.getWidth())/t.getPageWidth(),(y+a*.22f)/t.getPageHeight());
      glyphs.append(str);for(int k=0;k<str.length();k++){bounds.add(b);baselines.add(y/t.getPageHeight());spaces.add(Math.max(.0001f,t.getWidthOfSpace()/t.getPageWidth()));directions.add(t.getDir()==0); }
     }
    };
    tracker.setStartPage(pg+1);tracker.setEndPage(pg+1);tracker.getText(doc);
    StringBuilder raw=new StringBuilder();for(String run:runs)raw.append(run);
    // Form XObjects, missing glyphs, reordered/duplicate hidden text or truncation may defeat exact alignment. Never guess.
    if(!raw.toString().equals(glyphs.toString()))return out;
    int cursor=0;
    for(int i=0;i<runs.size()&&i<3000;i++){
     String value=runs.get(i);int start=cursor;
     cursor=start+value.length();RectF b=new RectF(bounds.get(start));boolean horizontal=directions.get(start);float baseline=baselines.get(start),space=spaces.get(start);
     for(int j=start+1;j<cursor;j++){b.union(bounds.get(j));if(!directions.get(j)||Math.abs(baselines.get(j)-baseline)>b.height()*.16f)horizontal=false;space=Math.max(space,spaces.get(j));}
     if(!horizontal||b.left<0||b.top<0||b.right>1||b.bottom>1||b.isEmpty())continue;
     Hit hit=new Hit(b,i,value,null);hit.horizontal=true;hit.baseline=baseline;hit.spaceWidth=space;out.add(hit);
    }
   }
  }catch(Exception|OutOfMemoryError ignored){}
  return out;
 }
}


