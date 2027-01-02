package studio.paper.workspace;
import android.app.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import org.json.*;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;

final class Desk {
 final Shelf shelf;
 final Home h;
 final String workspace;
 final SharedPreferences meta;
 final ArrayList<Item> items=new ArrayList<>();
 final class Item {
  Shelf.Entry entry;JSONObject original;
  String name,key;long recent;boolean star;
  Item(Shelf.Entry e){entry=e;key=shelf.prefix(e);name=e.name;recent=e.last;star=e.starred;}
  Item(JSONObject v){
   original=v;name=v.optString("name");key="organize:"+workspace+":"+v.optString("version_id")+":";
   recent=meta.getLong(key+"recent",0);star=meta.getBoolean(key+"star",false);
  }
  void open(int page){
   if(!active())return;
   if(entry!=null){shelf.openAt(entry,page);return;}
   try{h.openSourceAnchor(new JSONObject().put("version_id",original.getString("version_id")).put("page",Math.max(0,page)).put("resume",page<0));}
   catch(Exception ex){h.msg("无法打开文件");}
  }
 }
 Desk(Shelf owner){shelf=owner;h=owner.h;workspace=owner.workspace;meta=owner.meta;for(Shelf.Entry e:owner.all)items.add(new Item(e));}
 boolean active(){return !h.isDestroyed()&&!h.isFinishing()&&h.current==null&&workspace.equals(h.intake.workspace());}
 void attach(LinearLayout parent){
  LinearLayout quick=h.box(1);parent.addView(quick,-1,-2);
  h.work.execute(()->{
   JSONArray versions;
   try{versions=h.intake.store.listVersions(workspace);}catch(Exception e){versions=new JSONArray();}
   JSONArray sources=versions;
   h.runOnUiThread(()->{
    if(!active()||shelf!=h.activeShelf)return;
    for(int i=0;i<sources.length();i++){Item item=new Item(sources.optJSONObject(i));if(!meta.getBoolean(item.key+"trash",false))items.add(item);}
    items.sort((a,b)->Long.compare(b.recent,a.recent));
    draw(quick);
   });
  });
 }
 void draw(LinearLayout quick){
  quick.removeAllViews();
  if(items.isEmpty())return;
  HorizontalScrollView sc=new HorizontalScrollView(h);sc.setHorizontalScrollBarEnabled(false);
  LinearLayout row=h.box(shelf.wide?1:0);
  if(shelf.wide)quick.addView(row,-1,-2);
  else{sc.addView(row);quick.addView(sc,-1,-2);}
  boolean first=true;int shown=0;
  for(int pass=0;pass<2;pass++)for(Item i:items){
   if(pass==0?(i.recent==0||shown>=(shelf.wide?2:4)):!i.star)continue;
   String category=pass==1?"★ 常用文件":first?"继续阅读":"最近阅读";first=false;
   TextView tile=h.action(category+"\n"+i.name,()->i.open(-1));
   tile.setSingleLine(false);tile.setMaxLines(2);tile.setEllipsize(android.text.TextUtils.TruncateAt.END);
   tile.setTextSize(14);tile.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);tile.setPadding(h.dp(12),0,h.dp(12),0);
   h.touch(tile,h.tint(),14);tile.setTextColor(h.onTint());
   tile.setOnLongClickListener(v->{h.popup(i.name,new String[]{i.star?"取消常用":"设为常用"},n->{
    if(!active())return;meta.edit().putBoolean(i.key+"star",!i.star).apply();h.refreshLibraries();
   });return true;});
   tile.setMinHeight(h.dp(64));row.addView(tile,shelf.wide?-1:h.dp(172),-2);h.gap(row,8);shown++;
   if(shown>=(shelf.wide?3:16))break;
  }
  if(shown>0)h.gap(quick,12);
 }
 static int matchPage(JSONObject doc,String query){
  JSONArray layout=doc.optJSONArray("layout");if(layout==null)return -1;
  StringBuilder joined=new StringBuilder();int page=-1,previous=-1;
  for(int i=0;i<layout.length();i++){
   JSONObject region=layout.optJSONObject(i);if(region==null)continue;
   int index=region.optInt("page");String sig=region.optString("signature");
   if(!sig.startsWith("text:"))continue;
   String text=sig.substring(5).toLowerCase(Locale.ROOT);
   if(text.contains(query))return index;
   if(previous!=index){joined.setLength(0);previous=index;}
   joined.append(text);if(joined.indexOf(query)>=0)return index;
  }
  JSONArray blocks=doc.optJSONArray("blocks");
  if(blocks!=null)for(int i=0;i<blocks.length();i++){
   JSONObject b=blocks.optJSONObject(i);if(b==null||!b.optString("text").toLowerCase(Locale.ROOT).contains(query))continue;
   for(int j=0;j<layout.length();j++)if(layout.optJSONObject(j)!=null&&layout.optJSONObject(j).optString("block_id").equals(b.optString("block_id")))return layout.optJSONObject(j).optInt("page");
  }
  return page;
 }
 volatile int serial;
 void search(){
  Dialog dialog=new Dialog(h,android.R.style.Theme_Material_NoActionBar);
  LinearLayout root=h.box(1),head=h.box(0),results=h.box(1);root.setBackgroundColor(h.bg());root.addView(head);
  EditText input=new EditText(h);input.setSingleLine();input.setHint("搜索文件名、目录或正文");input.setTextColor(h.ink());input.setHintTextColor(h.gray());
  head.addView(h.action("返回",dialog::dismiss));h.cell(head,input);
  ScrollView sc=new ScrollView(h);sc.addView(results);h.fill(root,sc);
  java.util.concurrent.ExecutorService worker=java.util.concurrent.Executors.newSingleThreadExecutor();
  Runnable search=()->{
   int ticket=++serial;String q=input.getText().toString().trim().toLowerCase(Locale.ROOT);
   results.removeAllViews();TextView status=h.label("搜索中…",14);results.addView(status);
   ArrayList<Item> snapshot=new ArrayList<>(items);
   worker.execute(()->{
    int hits=0,skipped=0;
    for(Item item:snapshot){
     if(serial!=ticket)return;
     int page=-1;boolean name=item.name.toLowerCase(Locale.ROOT).contains(q);
     if(item.entry!=null)name|=shelf.path(item.entry).toLowerCase(Locale.ROOT).contains(q);
     try{
      if(!q.isEmpty()&&item.entry!=null){
       PaperEditor.Document d=PaperEditor.Document.existing(h.composerRoot(workspace),item.entry.id);
       page=matchPage(d.get(),q);
      }else if(!q.isEmpty()){
       File file=h.intake.displayFile(item.original,null);
       try(PDDocument doc=PDDocument.load(file)){
        PDFTextStripper strip=new PDFTextStripper();
        for(int i=0;i<doc.getNumberOfPages();i++){
         if(serial!=ticket)return;
         strip.setStartPage(i+1);strip.setEndPage(i+1);
         if(strip.getText(doc).toLowerCase(Locale.ROOT).contains(q)){page=i;break;}
        }
       }
      }
     }catch(Exception|OutOfMemoryError e){skipped++;}
     if(!name&&page<0)continue;
     hits++;int found=page;
     h.runOnUiThread(()->{
      if(serial!=ticket||!active())return;
      TextView row=h.action(item.name+(found<0?"":"  ·  第 "+(found+1)+" 页"),()->{dialog.dismiss();item.open(found);});
      row.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);results.addView(row,-1,-2);
     });
    }
    String summary=hits+" 个文件"+(skipped==0?"":" · "+skipped+" 个文件正文无法读取");
    h.runOnUiThread(()->{if(serial==ticket)status.setText(summary);});
   });
  };
  input.addTextChangedListener(new android.text.TextWatcher(){
   public void beforeTextChanged(CharSequence s,int a,int b,int c){}
   public void onTextChanged(CharSequence s,int a,int b,int c){}
   public void afterTextChanged(android.text.Editable e){serial++;input.removeCallbacks(search);input.postDelayed(search,320);}
  });
  dialog.setOnDismissListener(q->{serial++;input.removeCallbacks(search);worker.shutdownNow();});
  dialog.setContentView(root);dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);dialog.show();input.requestFocus();search.run();
 }
}
