package studio.paper.workspace;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.RectF;
import android.view.MotionEvent;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.*;

/** Persistent vector annotation layer. Canonical page coordinates are unrotated crop (top-left, 0..1). */
final class PaperInk {
 enum Mode { PEN, HIGHLIGHT, LINE, ERASER, LASSO }
 static final int MAX_POINTS=50000, MAX_HISTORY=20, MAX_STROKES=3000;
 static final class Sample {
  final float x,y,pressure;
  Sample(float x,float y,float pressure){
   if(!Float.isFinite(x)||!Float.isFinite(y)||!Float.isFinite(pressure))throw new IllegalArgumentException("non-finite point");
   this.x=Math.min(1,Math.max(0,x));this.y=Math.min(1,Math.max(0,y));this.pressure=Math.min(1,Math.max(.05f,pressure));
  }
  JSONArray json() throws Exception{return new JSONArray().put(x).put(y).put(pressure);}
  static Sample parse(JSONArray a)throws Exception{return new Sample((float)a.getDouble(0),(float)a.getDouble(1),(float)a.getDouble(2));}
 }
 static final class Stroke {
  final String id;
  final Mode mode;
  final int color;
  final float width;
  final List<Sample> points;
  final String anchorId,blockId;
  final boolean needsReview;
  Stroke(String id,Mode mode,int color,float width,List<Sample> samples,String anchor,String block,boolean review){
   if(id==null||id.isEmpty()||samples.isEmpty()||samples.size()>MAX_POINTS||!Float.isFinite(width)||width<=0||width>.2f)throw new IllegalArgumentException("invalid stroke");
   if(mode!=Mode.PEN&&mode!=Mode.HIGHLIGHT&&mode!=Mode.LINE)throw new IllegalArgumentException("invalid stroke style");
   this.id=id;this.mode=mode;this.color=color;this.width=width;this.points=Collections.unmodifiableList(new ArrayList<>(samples));
   anchorId=anchor;blockId=block;needsReview=review;
  }
  JSONObject json()throws Exception{
   JSONArray vector=new JSONArray();for(Sample p:points)vector.put(p.json());
   return new JSONObject().put("annotation_id",id).put("mode",mode.name()).put("color",color).put("width",width).put("vector",vector)
    .put("anchor_id",anchorId==null?JSONObject.NULL:anchorId).put("block_id",blockId==null?JSONObject.NULL:blockId).put("needs_review",needsReview);
  }
  static Stroke parse(JSONObject o)throws Exception{
   JSONArray a=o.getJSONArray("vector");List<Sample> points=new ArrayList<>();for(int i=0;i<a.length();i++)points.add(Sample.parse(a.getJSONArray(i)));
   return new Stroke(o.getString("annotation_id"),Mode.valueOf(o.getString("mode")),o.getInt("color"),(float)o.getDouble("width"),points,
    o.isNull("anchor_id")?null:o.getString("anchor_id"),o.isNull("block_id")?null:o.getString("block_id"),o.optBoolean("needs_review",false));
  }
  RectF bounds(){
   Sample a=points.get(0);RectF r=new RectF(a.x,a.y,a.x,a.y);
   for(Sample p:points){r.left=Math.min(r.left,p.x);r.right=Math.max(r.right,p.x);r.top=Math.min(r.top,p.y);r.bottom=Math.max(r.bottom,p.y);}
   return r;
  }
 }
 final PaperStore store;
 final String versionId;
 final int page;
 Mode mode=Mode.PEN;
 int color=Color.BLACK;
 float width=.004f;
 float eraserRadius=.02f;
 boolean fingerDrawing=false;
 private long revision;
 private ArrayList<Stroke> strokes=new ArrayList<>();
 private ArrayDeque<String> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
 private final LinkedHashSet<String> selected=new LinkedHashSet<>();
 private ArrayList<Sample> gesture=new ArrayList<>();
 private int pointer=-1;
 private Mode activeMode;
 private String beforeGesture;
 private PaperInk(PaperStore store,String versionId,int page){this.store=store;this.versionId=versionId;this.page=page;}
 static PaperInk load(PaperStore store,String versionId,int page)throws Exception{
  store.getPage(versionId,page);
  PaperInk v=new PaperInk(store,versionId,page);
  SQLiteDatabase db=store.getWritableDatabase();init(db);
  try(Cursor c=db.rawQuery("SELECT revision,strokes,undo_log,redo_log FROM paper_ink WHERE version_id=? AND page=?",new String[]{versionId,String.valueOf(page)})){
   if(c.moveToFirst()){
    v.revision=c.getLong(0);v.strokes=parse(c.getString(1));v.undo=parseHistory(c.getString(2));v.redo=parseHistory(c.getString(3));
   }
  }
  return v;
 }
 private static void init(SQLiteDatabase db){
  // This extension has its own schema and shares the authoritative workspace DB.
  // IF NOT EXISTS creates the additive table for users upgrading from the first PaperStore schema.
  db.execSQL("CREATE TABLE IF NOT EXISTS paper_ink(version_id TEXT NOT NULL,page INTEGER NOT NULL,revision INTEGER NOT NULL,strokes TEXT NOT NULL,undo_log TEXT NOT NULL,redo_log TEXT NOT NULL,updated_at INTEGER NOT NULL,PRIMARY KEY(version_id,page),FOREIGN KEY(version_id,page) REFERENCES pages(version_id,page))");
 }
 long revision(){return revision;}
 List<Stroke> strokes(){return Collections.unmodifiableList(new ArrayList<>(strokes));}
 Set<String> selected(){return Collections.unmodifiableSet(new LinkedHashSet<>(selected));}
 String vectors()throws Exception{return serialize(strokes);}
 private static String serialize(List<Stroke> list)throws Exception{
  JSONArray a=new JSONArray();int n=0;Set<String> ids=new HashSet<>();
  if(list.size()>MAX_STROKES)throw new IllegalArgumentException("too many annotations");
  for(Stroke s:list){
   if(!ids.add(s.id))throw new IllegalArgumentException("duplicate annotation ID");
   n+=s.points.size();if(n>MAX_POINTS)throw new IllegalArgumentException("too many annotation points");
   a.put(s.json());
  }
  return a.toString();
 }
 private static ArrayList<Stroke> parse(String text)throws Exception{
  JSONArray a=new JSONArray(text);ArrayList<Stroke> out=new ArrayList<>();for(int i=0;i<a.length();i++)out.add(Stroke.parse(a.getJSONObject(i)));serialize(out);return out;
 }
 private static ArrayDeque<String> parseHistory(String raw)throws Exception{
  JSONArray a=new JSONArray(raw);ArrayDeque<String> result=new ArrayDeque<>();
  for(int i=0;i<a.length();i++){String stamp=a.getString(i);parse(stamp);result.addLast(stamp);}
  if(result.size()>MAX_HISTORY)throw new IllegalArgumentException("too many history states");
  return result;
 }
 private static String history(ArrayDeque<String> history){
  JSONArray a=new JSONArray();for(String stamp:history)a.put(stamp);return a.toString();
 }
 private static void append(ArrayDeque<String> stack,String stamp){stack.addLast(stamp);while(stack.size()>MAX_HISTORY)stack.removeFirst();}
 private static ContentValues row(String version,int page,long revision,String content,ArrayDeque<String> undo,ArrayDeque<String> redo){
  ContentValues v=new ContentValues();v.put("version_id",version);v.put("page",page);v.put("revision",revision);v.put("strokes",content);
  v.put("undo_log",history(undo));v.put("redo_log",history(redo));v.put("updated_at",System.currentTimeMillis());return v;
 }
 /** Compare-and-swap the whole annotation page. Same DB transaction as revision and undo journal. */
 synchronized void save()throws Exception{
  String content=serialize(strokes);
  // Android CursorWindow has bounded capacity; retain a bounded local undo journal.
  if(content.length()>600000)throw new IllegalStateException("此页笔迹容量已满，请拆分页面");
  while((long)content.length()+history(undo).length()+history(redo).length()>1200000L){
   if(!undo.isEmpty())undo.removeFirst();else if(!redo.isEmpty())redo.removeFirst();else throw new IllegalStateException("笔迹容量已满");
  }
  SQLiteDatabase db=store.getWritableDatabase();init(db);
  db.beginTransaction();
  try{
   ContentValues values=row(versionId,page,revision+1,content,undo,redo);
   int updated=db.update("paper_ink",values,"version_id=? AND page=? AND revision=?",new String[]{versionId,String.valueOf(page),String.valueOf(revision)});
   if(updated!=1){
    if(revision!=0||db.insertWithOnConflict("paper_ink",null,values,SQLiteDatabase.CONFLICT_IGNORE)<0)
     throw new IllegalStateException("Annotation version conflict; reopen or retain your draft");
   }
   db.setTransactionSuccessful();
  }finally{db.endTransaction();}
  revision++;
 }
 private void transact(String before)throws Exception{
  final String next;
  try{next=serialize(strokes);}catch(Exception e){strokes=parse(before);retainSelection();throw e;}
  if(before.equals(next))return;
  ArrayDeque<String> oldUndo=new ArrayDeque<>(undo),oldRedo=new ArrayDeque<>(redo);
  append(undo,before);redo.clear();
  try{save();}catch(Exception e){undo=oldUndo;redo=oldRedo;strokes=parse(before);retainSelection();throw e;}
 }
 private void retainSelection(){
  HashSet<String> ids=new HashSet<>();for(Stroke s:strokes)ids.add(s.id);selected.retainAll(ids);
 }
 boolean canUndo(){return !undo.isEmpty();} boolean canRedo(){return !redo.isEmpty();}
 boolean undo()throws Exception{return travel(undo,redo);}
 boolean redo()throws Exception{return travel(redo,undo);}
 private boolean travel(ArrayDeque<String> from,ArrayDeque<String> to)throws Exception{
  if(pointer>=0||from.isEmpty())return false;
  String before=serialize(strokes);ArrayDeque<String> oldFrom=new ArrayDeque<>(from),oldTo=new ArrayDeque<>(to);
  strokes=parse(from.removeLast());append(to,before);
  try{save();retainSelection();return true;}
  catch(Exception e){from.clear();from.addAll(oldFrom);to.clear();to.addAll(oldTo);strokes=parse(before);throw e;}
 }
 private static PointF toDisplay(float x,float y,int rotation){
  switch((rotation%360+360)%360){case 90:return new PointF(1-y,x);case 180:return new PointF(1-x,1-y);case 270:return new PointF(y,1-x);default:return new PointF(x,y);}
 }
 private static Sample canonical(float x,float y,float pressure,RectF page,int rotation){
  if(page.width()<=0||page.height()<=0)throw new IllegalArgumentException("empty display page");
  PointF p=toDisplay((x-page.left)/page.width(),(y-page.top)/page.height(),-rotation);
  return new Sample(p.x,p.y,pressure);
 }
 private PointF pixel(Sample p,RectF page,int rotation){
  PointF d=toDisplay(p.x,p.y,rotation);
  return new PointF(page.left+d.x*page.width(),page.top+d.y*page.height());
 }
 static float pressureWidth(float base,float pressure){return base*(.25f+.75f*Math.max(.05f,Math.min(1f,pressure)));}
 private void paint(Canvas canvas,RectF page,int rotation,Stroke s,Paint p){
  p.setColor(s.color);p.setAlpha(s.mode==Mode.HIGHLIGHT?85:Color.alpha(s.color));
  p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setPathEffect(null);
  float base=s.width*Math.min(page.width(),page.height());
  PointF last=pixel(s.points.get(0),page,rotation);
  if(s.mode==Mode.HIGHLIGHT||s.mode==Mode.LINE){
   p.setStrokeWidth(base);
   if(s.points.size()==1){p.setStyle(Paint.Style.FILL);canvas.drawCircle(last.x,last.y,base/2,p);return;}
   Path path=new Path();path.moveTo(last.x,last.y);
   for(int i=1;i<s.points.size();i++){PointF z=pixel(s.points.get(i),page,rotation);path.lineTo(z.x,z.y);}
   canvas.drawPath(path,p);return;
  }
  p.setStrokeWidth(pressureWidth(base,s.points.get(0).pressure));
  if(s.points.size()==1){p.setStyle(Paint.Style.FILL);canvas.drawCircle(last.x,last.y,p.getStrokeWidth()/2,p);return;}
  for(int i=1;i<s.points.size();i++){
   Sample a=s.points.get(i-1),b=s.points.get(i);
   PointF next=pixel(b,page,rotation);
   p.setStrokeWidth(pressureWidth(base,(a.pressure+b.pressure)*.5f));canvas.drawLine(last.x,last.y,next.x,next.y,p);
   last=next;
  }
 }
 /** Draw under page clipping, no baked bitmap. */
 void draw(Canvas canvas,RectF page,int rotation){
  Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);int saved=canvas.save();canvas.clipRect(page);
  try{
   for(Stroke s:strokes){
    paint(canvas,page,rotation,s,p);
    if(selected.contains(s.id)){
     RectF r=s.bounds();PointF a=pixel(new Sample(r.left,r.top,1),page,rotation),b=pixel(new Sample(r.right,r.bottom,1),page,rotation);
     p.setColor(Color.BLUE);p.setAlpha(255);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2);p.setPathEffect(new DashPathEffect(new float[]{6,4},0));
     RectF box=new RectF(Math.min(a.x,b.x)-4,Math.min(a.y,b.y)-4,Math.max(a.x,b.x)+4,Math.max(a.y,b.y)+4);canvas.drawRect(box,p);
    }
   }
   if(!gesture.isEmpty()&&activeMode!=null){
    if(activeMode==Mode.LASSO){
     p.setColor(Color.BLUE);p.setAlpha(200);p.setStrokeWidth(2);p.setStyle(Paint.Style.STROKE);p.setPathEffect(new DashPathEffect(new float[]{6,4},0));
     Path path=new Path();PointF a=pixel(gesture.get(0),page,rotation);path.moveTo(a.x,a.y);
     for(int i=1;i<gesture.size();i++){PointF b=pixel(gesture.get(i),page,rotation);path.lineTo(b.x,b.y);}path.close();canvas.drawPath(path,p);
    }else if(activeMode!=Mode.ERASER)paint(canvas,page,rotation,new Stroke("preview",activeMode,color,width,gesture,null,null,false),p);
   }
  }finally{canvas.restoreToCount(saved);}
 }
 private static float segmentDistance(float x,float y,Sample a,Sample b){
  float dx=b.x-a.x,dy=b.y-a.y,t=((x-a.x)*dx+(y-a.y)*dy)/Math.max(1e-12f,dx*dx+dy*dy);
  t=Math.max(0,Math.min(1,t));return (float)Math.hypot(x-a.x-t*dx,y-a.y-t*dy);
 }
 private static float segmentDistance(Sample a,Sample b,Sample c,Sample d){
  if(intersects(a,b,c,d))return 0;
  return Math.min(Math.min(segmentDistance(a.x,a.y,c,d),segmentDistance(b.x,b.y,c,d)),
   Math.min(segmentDistance(c.x,c.y,a,b),segmentDistance(d.x,d.y,a,b)));
 }
 private static float ccw(Sample a,Sample b,Sample c){return (b.x-a.x)*(c.y-a.y)-(c.x-a.x)*(b.y-a.y);}
 private static boolean intersects(Sample a,Sample b,Sample c,Sample d){
  if(Math.max(a.x,b.x)<Math.min(c.x,d.x)||Math.max(c.x,d.x)<Math.min(a.x,b.x)||
     Math.max(a.y,b.y)<Math.min(c.y,d.y)||Math.max(c.y,d.y)<Math.min(a.y,b.y))return false;
  return ccw(a,b,c)*ccw(a,b,d)<=0&&ccw(c,d,a)*ccw(c,d,b)<=0;
 }
 private void eraseSegment(Sample a,Sample b){
  Iterator<Stroke> it=strokes.iterator();
  while(it.hasNext()){
   Stroke s=it.next();float threshold=eraserRadius+s.width*.5f;boolean hit=false;
   for(int i=0;i<s.points.size();i++){
    if(segmentDistance(a,b,s.points.get(Math.max(0,i-1)),s.points.get(i))<=threshold){hit=true;break;}
   }
   if(hit){selected.remove(s.id);it.remove();}
  }
 }
 private static boolean inside(Sample p,List<Sample> polygon){
  boolean in=false;
  for(int i=0,j=polygon.size()-1;i<polygon.size();j=i++){
   Sample a=polygon.get(i),b=polygon.get(j);
   if(((a.y>p.y)!=(b.y>p.y))&&(p.x<(b.x-a.x)*(p.y-a.y)/(b.y-a.y)+a.x))in=!in;
  }
  return in;
 }
 Set<String> selectPolygon(List<Sample> polygon){
  selected.clear();if(polygon.size()<3)return selected();
  for(Stroke s:strokes){
   boolean found=false;
   for(int j=0;j<s.points.size();j++){
    Sample p=s.points.get(j),previous=s.points.get(Math.max(0,j-1));
    if(inside(p,polygon)){found=true;break;}
    for(int i=0;i<polygon.size();i++)if(intersects(previous,p,polygon.get(i),polygon.get((i+1)%polygon.size()))){found=true;break;}
    if(found)break;
   }
   if(found)selected.add(s.id);
  }
  return selected();
 }
 /** Returns false for finger touch by default, allowing Board to pan/zoom instead of drawing. */
 boolean handle(MotionEvent e,RectF page,int rotation)throws Exception{
  int action=e.getActionMasked();int index=e.getActionIndex();
  if(action==MotionEvent.ACTION_DOWN){
   boolean pen=e.getToolType(index)==MotionEvent.TOOL_TYPE_STYLUS||e.getToolType(index)==MotionEvent.TOOL_TYPE_ERASER;
   if(!pen&&!fingerDrawing)return false;
   if(!page.contains(e.getX(index),e.getY(index)))return false;
   pointer=e.getPointerId(index);gesture.clear();beforeGesture=serialize(strokes);
   activeMode=e.getToolType(index)==MotionEvent.TOOL_TYPE_ERASER?Mode.ERASER:mode;
   addPoint(canonical(e.getX(index),e.getY(index),e.getPressure(index),page,rotation));return true;
  }
  if(pointer<0)return false;
  if(action==MotionEvent.ACTION_CANCEL){strokes=parse(beforeGesture);gesture.clear();pointer=-1;activeMode=null;retainSelection();return true;}
  // Suppress accidental palm touches when a stylus owns the gesture.
  if(action==MotionEvent.ACTION_POINTER_DOWN)return true;
  index=e.findPointerIndex(pointer);
  if(index<0)return true;
  if(action==MotionEvent.ACTION_MOVE){
   for(int i=0;i<e.getHistorySize();i++)addPoint(canonical(e.getHistoricalX(index,i),e.getHistoricalY(index,i),e.getHistoricalPressure(index,i),page,rotation));
   addPoint(canonical(e.getX(index),e.getY(index),e.getPressure(index),page,rotation));return true;
  }
  if(action==MotionEvent.ACTION_UP||(action==MotionEvent.ACTION_POINTER_UP&&e.getPointerId(e.getActionIndex())==pointer)){
   addPoint(canonical(e.getX(index),e.getY(index),e.getPressure(index),page,rotation));
   if(activeMode==Mode.LASSO)selectPolygon(gesture);
   else if(activeMode!=Mode.ERASER)strokes.add(new Stroke(UUID.randomUUID().toString(),activeMode,color,width,gesture,null,null,false));
   String before=beforeGesture;gesture.clear();pointer=-1;activeMode=null;transact(before);return true;
  }
  return true;
 }
 private void addPoint(Sample next){
  if(gesture.size()>=MAX_POINTS)return;
  Sample prev=gesture.isEmpty()?next:gesture.get(gesture.size()-1);
  if(activeMode==Mode.ERASER)eraseSegment(prev,next);
  if(activeMode==Mode.LINE&&gesture.size()>=2){gesture.set(1,next);return;}
  if(gesture.isEmpty()||Math.abs(prev.x-next.x)>.0002f||Math.abs(prev.y-next.y)>.0002f||Math.abs(prev.pressure-next.pressure)>.01f)gesture.add(next);
 }
 /** Also usable for keyboard/tool accessibility and instrumentation. */
 String addStroke(Mode style,int color,float width,List<Sample> points)throws Exception{
  String before=serialize(strokes),id=UUID.randomUUID().toString();
  strokes.add(new Stroke(id,style,color,width,points,null,null,false));transact(before);return id;
 }
 boolean erase(float x,float y)throws Exception{
  String before=serialize(strokes);Sample p=new Sample(x,y,1);eraseSegment(p,p);transact(before);return !before.equals(serialize(strokes));
 }
 void moveSelected(float dx,float dy)throws Exception{
  if(!Float.isFinite(dx)||!Float.isFinite(dy))throw new IllegalArgumentException("invalid move");
  if(selected.isEmpty()||(dx==0&&dy==0))return;
  String before=serialize(strokes);float left=1,top=1,right=0,bottom=0;
  for(Stroke s:strokes)if(selected.contains(s.id)){RectF r=s.bounds();left=Math.min(left,r.left);top=Math.min(top,r.top);right=Math.max(right,r.right);bottom=Math.max(bottom,r.bottom);}
  dx=Math.max(-left,Math.min(1-right,dx));dy=Math.max(-top,Math.min(1-bottom,dy));
  for(int i=0;i<strokes.size();i++){
   Stroke s=strokes.get(i);if(!selected.contains(s.id))continue;
   ArrayList<Sample> moved=new ArrayList<>();for(Sample p:s.points)moved.add(new Sample(p.x+dx,p.y+dy,p.pressure));
   strokes.set(i,new Stroke(s.id,s.mode,s.color,s.width,moved,s.anchorId,s.blockId,s.needsReview||s.anchorId!=null||s.blockId!=null));
  }
  transact(before);
 }
 boolean deleteSelected()throws Exception{
  String before=serialize(strokes);
  Iterator<Stroke> i=strokes.iterator();while(i.hasNext())if(selected.contains(i.next().id))i.remove();
  selected.clear();transact(before);return !before.equals(serialize(strokes));
 }
 void attachSelected(String anchorId,String blockId)throws Exception{
  if(selected.isEmpty())return;
  if(anchorId!=null){
   JSONObject a=store.getAnchor(anchorId);
   if(!versionId.equals(a.getString("version_id"))||page!=a.getInt("page"))throw new IllegalArgumentException("anchor belongs to another source page");
  }
  if(blockId!=null){
   JSONObject version=store.getVersion(versionId),block=store.getBlock(blockId);
   if(!version.getString("workspace_id").equals(block.getString("workspace_id")))throw new IllegalArgumentException("block belongs to another workspace");
   if(anchorId!=null){
    JSONArray sources=store.getSources(blockId);boolean found=false;
    for(int i=0;i<sources.length();i++)if(anchorId.equals(sources.getJSONObject(i).getString("anchor_id")))found=true;
    if(!found)throw new IllegalArgumentException("block doesn't cite the selected anchor");
   }
  }
  String before=serialize(strokes);
  for(int i=0;i<strokes.size();i++){
   Stroke s=strokes.get(i);if(selected.contains(s.id))strokes.set(i,new Stroke(s.id,s.mode,s.color,s.width,s.points,anchorId,blockId,false));
  }
  transact(before);
 }
}
