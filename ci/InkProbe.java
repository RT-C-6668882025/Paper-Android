package studio.paper.workspace;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import org.json.*;
import java.io.*;
import java.util.*;

final class InkProbe {
 static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
 static PaperInk.Sample p(float x,float y,float pressure){return new PaperInk.Sample(x,y,pressure);}
 static MotionEvent event(int action,int tool,float x,float y,float pressure){
  MotionEvent.PointerProperties prop=new MotionEvent.PointerProperties();prop.id=0;prop.toolType=tool;
  MotionEvent.PointerCoords c=new MotionEvent.PointerCoords();c.x=x;c.y=y;c.pressure=pressure;c.size=.1f;
  long now=SystemClock.uptimeMillis();
  return MotionEvent.obtain(now,now,action,1,new MotionEvent.PointerProperties[]{prop},new MotionEvent.PointerCoords[]{c},0,0,1,1,0,0,InputDevice.SOURCE_STYLUS,0);
 }
 static boolean send(PaperInk ink,RectF page,int action,int tool,float x,float y,float pressure)throws Exception{
  MotionEvent e=event(action,tool,x,y,pressure);
  try{return ink.handle(e,page,90);}finally{e.recycle();}
 }
 static void run(Context ctx)throws Exception{
  String dbName="ink-probe-"+UUID.randomUUID()+".db";
  PaperStore store=new PaperStore(ctx,dbName);
  String version=null;
  try{
   JSONObject imported=store.importSource("ink-probe","content://fixture/ink","ink.txt","text/plain",1,new ByteArrayInputStream("synthetic immutable source".getBytes("UTF-8")));
   version=imported.getString("version_id");
   JSONObject anchor=store.saveAnchor(version,0,new JSONArray().put(new JSONArray().put(.1).put(.1).put(.3).put(.3)),"source phrase","context",-1,-1);
   JSONObject block=store.createDraft("ink-probe","human","source phrase",new JSONArray().put(anchor.getString("anchor_id")));
   PaperInk ink=PaperInk.load(store,version,0);
   RectF display=new RectF(0,0,200,300);
   check(!send(ink,display,MotionEvent.ACTION_DOWN,MotionEvent.TOOL_TYPE_FINGER,100,100,.6f),"finger routes to page pan");
   check(send(ink,display,MotionEvent.ACTION_DOWN,MotionEvent.TOOL_TYPE_STYLUS,170,30,.25f),"stylus accepted");
   check(send(ink,display,MotionEvent.ACTION_MOVE,MotionEvent.TOOL_TYPE_STYLUS,160,60,.9f),"stylus move accepted");
   check(send(ink,display,MotionEvent.ACTION_UP,MotionEvent.TOOL_TYPE_STYLUS,150,90,.9f),"stylus up accepted");
   check(ink.strokes().size()==1,"stylus stroke exists");
   PaperInk.Stroke s=ink.strokes().get(0);
   check(Math.abs(s.points.get(0).x-.1f)<.01&&Math.abs(s.points.get(0).y-.15f)<.01,"90-degree canonical coordinate inversion");
   check(PaperInk.pressureWidth(.01f,.9f)>PaperInk.pressureWidth(.01f,.25f),"pressure changes thickness");
   check(s.points.get(0).pressure<s.points.get(1).pressure,"pressure retained");
   int before=ink.strokes().size();
   send(ink,display,MotionEvent.ACTION_DOWN,MotionEvent.TOOL_TYPE_STYLUS,130,100,.5f);
   send(ink,display,MotionEvent.ACTION_CANCEL,MotionEvent.TOOL_TYPE_STYLUS,130,120,.5f);
   check(ink.strokes().size()==before,"cancel does not persist draft");
   ink.addStroke(PaperInk.Mode.HIGHLIGHT,Color.YELLOW,.03f,Arrays.asList(p(.5f,.5f,1),p(.65f,.55f,1)));
   ink.addStroke(PaperInk.Mode.LINE,Color.RED,.005f,Arrays.asList(p(.7f,.7f,1),p(.9f,.8f,1)));
   check(ink.strokes().size()==3,"independent pen/highlight/line");
   Bitmap rendered=Bitmap.createBitmap(200,300,Bitmap.Config.ARGB_8888);rendered.eraseColor(Color.WHITE);ink.draw(new Canvas(rendered),display,90);
   int changed=0;for(int y=0;y<rendered.getHeight();y++)for(int x=0;x<rendered.getWidth();x++)if(rendered.getPixel(x,y)!=Color.WHITE)changed++;
   check(changed>0,"vector layer really rendered");rendered.recycle();
   check(ink.selectPolygon(Arrays.asList(p(0,0,1),p(.4f,0,1),p(.4f,.4f,1),p(0,.4f,1))).contains(s.id),"lasso selects stylus stroke only");
   check(ink.selected().size()==1,"lasso excludes other strokes");
   ink.attachSelected(anchor.getString("anchor_id"),block.getString("block_id"));
   check(ink.strokes().get(0).anchorId.equals(anchor.getString("anchor_id")),"source linked");
   ink.moveSelected(.05f,0);
   check(ink.strokes().get(0).needsReview,"anchor ambiguous after move is flagged");
   check(ink.undo()&&!ink.strokes().get(0).needsReview,"undo restores anchored state");
   check(ink.redo()&&ink.strokes().get(0).needsReview,"redo restores moved state");
   check(ink.erase(.6f,.53f),"eraser intersects highlight");
   check(ink.strokes().size()==2,"eraser only affected target");
   PaperInk stale=PaperInk.load(store,version,0);
   check(ink.undo()&&ink.strokes().size()==3,"erase undo");
   boolean conflict=false;try{stale.addStroke(PaperInk.Mode.PEN,Color.RED,.01f,Collections.singletonList(p(.4f,.4f,1)));}catch(IllegalStateException expected){conflict=true;}
   check(conflict&&stale.strokes().size()==2,"stale version rejected and local state restored");
   String expected=ink.vectors();long rev=ink.revision();
   store.close();store=new PaperStore(ctx,dbName);
   PaperInk reopened=PaperInk.load(store,version,0);
   check(reopened.revision()==rev&&reopened.vectors().equals(expected),"persistent reopen preserves exact vectors and source IDs");
   check(reopened.redo()&&reopened.strokes().size()==2,"redo journal survives reopen");
   check(store.openOriginal(version).isFile(),"source retains managed immutable copy");
  }finally{store.close();ctx.deleteDatabase(dbName);}
 }
}
