package studio.paper.workspace;

import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;

/** One snapshot of the current workspace. No document bodies retained in the view tree. */
final class Shelf {
 final Home h;
 final SharedPreferences meta;
 final String workspace;
 final Map<String,List<Entry>> books=new TreeMap<>();
 final List<Entry> all=new ArrayList<>();
 final LinearLayout details;
 final boolean wide;
 final List<TextView> choices=new ArrayList<>();
 final List<String> keys=new ArrayList<>();
 static final class Entry {
  String name,id,book;long last;boolean starred;
 }
 Shelf(Home home,String ws,SharedPreferences prefs,JSONArray docs){
  h=home;workspace=ws;meta=prefs;wide=h.wide();details=h.box(1);details.setGravity(Gravity.TOP);
  for(int i=0;i<docs.length();i++){
   JSONObject doc=docs.optJSONObject(i);if(doc==null||doc.optBoolean("pending_review"))continue;
   Entry e=new Entry();e.id=doc.optString("document_id");String k=prefix(e);
   if(meta.getBoolean(k+"trash",false))continue;
   e.book=PaperEditor.Document.libraryName(doc);e.name=meta.getString(k+"name",doc.optString("title","未命名讲义"));
   e.last=meta.getLong(k+"recent",0);e.starred=meta.getBoolean(k+"star",false);
   all.add(e);books.computeIfAbsent(e.book,n->new ArrayList<>()).add(e);
  }
  all.sort((a,b)->Long.compare(b.last,a.last));
 }
 String prefix(Entry e){return "organize:"+workspace+":pdf-"+e.id+":";}
 TextView heading(String title){
  TextView v=h.label(title,19);v.setTypeface(Typeface.DEFAULT_BOLD);v.setAccessibilityHeading(true);v.setPadding(h.dp(4),h.dp(6),h.dp(4),h.dp(12));return v;
 }
 void render(){
  LinearLayout root=h.list;boolean first=root.getChildCount()==0;root.removeAllViews();
  if(h.chosenBook!=null&&!books.containsKey(h.chosenBook))h.chosenBook=null;
  LinearLayout rail=h.box(1);rail.setGravity(Gravity.TOP);
  if(wide){
   LinearLayout panes=h.box(0);panes.setGravity(Gravity.TOP);root.addView(panes,-1,-2);
   panes.addView(rail,h.dp(276),-2);h.gap(panes,24);h.cell(panes,details);
  }else{root.addView(rail,-1,-2);root.addView(details,-1,-2);}
  boolean stack=wide||h.getResources().getConfiguration().screenWidthDp<360||h.getResources().getConfiguration().fontScale>1.25f;
  LinearLayout quick=h.box(stack?1:0);
  TextView add=h.action("导入资料",()->h.pick(2)),write=h.action("新建讲义",h::newHandout);
  h.primary(add);h.leading(add,"import",add.getCurrentTextColor());
  h.touch(write,h.tint(),28);write.setTextColor(h.onTint());h.leading(write,"pen",h.onTint());
  for(TextView a:new TextView[]{add,write}){a.setMinimumHeight(h.dp(56));a.setPadding(h.dp(18),h.dp(10),h.dp(18),h.dp(10));}
  if(stack){quick.addView(add,-1,-2);h.gap(quick,10);quick.addView(write,-1,-2);}
  else{h.cell(quick,add);h.gap(quick,12);h.cell(quick,write);}
  rail.addView(quick,-1,-2);h.gap(rail,22);
  rail.addView(heading("知识库"),-1,-2);
  if(!books.isEmpty()){
   LinearLayout options=h.box(wide?1:0);
   if(wide)rail.addView(options,-1,-2);
   else{
    HorizontalScrollView scroll=new HorizontalScrollView(h);scroll.setHorizontalScrollBarEnabled(false);
    scroll.addView(options);rail.addView(scroll,-1,-2);h.gap(rail,18);
   }
   option(options,null,all.size());
   for(String name:books.keySet())option(options,name,books.get(name).size());
  }
  else if(wide){TextView note=h.label("保存第一份文档后，知识库会显示在这里。",15);note.setTextColor(h.gray());rail.addView(note);}
  draw(false);if(first)h.appear(root,true);
 }
 void option(LinearLayout parent,String key,int count){
  String name=key==null?"全部":key;TextView v=h.action(name+"  "+count,()->{
   if(Objects.equals(key,h.chosenBook))return;
   h.chosenBook=key;draw(true);
  });
  v.setContentDescription(name+"，"+count+" 份文档");h.truncate(v);
  v.setMaxWidth(h.dp(252));v.setGravity(Gravity.CENTER_VERTICAL);v.setPadding(h.dp(16),0,h.dp(16),0);
  if(!keys.isEmpty())h.gap(parent,wide?4:8);
  keys.add(key);choices.add(v);parent.addView(v,wide?-1:-2,-2);
  if(!wide&&Objects.equals(key,h.chosenBook))v.post(()->v.requestRectangleOnScreen(new android.graphics.Rect(0,0,v.getWidth(),v.getHeight()),true));
 }
 void draw(boolean animate){
  details.removeAllViews();
  for(int i=0;i<keys.size();i++){
   TextView v=choices.get(i);boolean selected=Objects.equals(keys.get(i),h.chosenBook);
   v.setSelected(selected);v.setTextColor(selected?h.onTint():h.gray());h.touch(v,selected?h.tint():h.surface(),wide?25:16);
   h.leading(v,selected?"check":keys.get(i)==null?"layers":"folder",v.getCurrentTextColor());
  }
  if(all.isEmpty()){
   LinearLayout empty=h.box(1);empty.setGravity(Gravity.CENTER);empty.setPadding(h.dp(24),h.dp(36),h.dp(24),h.dp(36));empty.setBackground(h.round(h.sheet(),28));
   TextView title=heading("从第一份讲义开始");title.setGravity(Gravity.CENTER);
   TextView hint=h.label("导入图片或 PDF，校对后保存到知识库。也可以从空白讲义开始。",15);hint.setGravity(Gravity.CENTER);hint.setLineSpacing(h.dp(4),1);hint.setTextColor(h.gray());
   empty.addView(mark("layers",0),h.dp(64),h.dp(64));h.gap(empty,14);empty.addView(title);empty.addView(hint);details.addView(empty,-1,-2);return;
  }
  List<Entry> items=h.chosenBook==null?all:books.get(h.chosenBook);
  LinearLayout title=h.box(0);TextView head=heading(h.chosenBook==null?(all.get(0).last>0?"文档":"全部文档"):h.chosenBook);
  h.truncate(head);h.cell(title,head);
  title.addView(h.action("管理",()->{Home.LibraryPanel panel=h.new LibraryPanel();panel.libraryName=h.chosenBook;panel.show();}));
  details.addView(title,-1,-2);h.gap(details,6);
  LinearLayout group=h.box(1);group.setBackground(h.round(h.sheet(),24));details.addView(group,-1,-2);
  int limit=Math.min(20,items.size());
  for(int i=0;i<limit;i++){
   Entry e=items.get(i);
   if(i>0){View line=new View(h);line.setBackgroundColor(h.surface());LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,h.dp(1));lp.setMarginStart(h.dp(78));group.addView(line,lp);}
   LinearLayout row=h.box(0);h.touch(row,0,20);row.setPadding(h.dp(16),h.dp(14),h.dp(12),h.dp(14));
   row.addView(mark("page",Math.floorMod(e.book.hashCode(),3)),h.dp(48),h.dp(52));h.gap(row,14);
   LinearLayout labels=h.box(1);TextView name=h.label(e.name,17);name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);name.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));name.setPadding(0,0,0,0);
   TextView info=h.label((e.starred?"已收藏  ·  ":"")+e.book+"  ·  PDF",14);info.setTextColor(h.gray());h.truncate(info);info.setPadding(0,h.dp(5),0,0);
   labels.addView(name);labels.addView(info);h.cell(row,labels);
   TextView arrow=h.label("›",20);arrow.setTextColor(h.gray());row.addView(arrow);
   row.setFocusable(true);row.setContentDescription(e.name+"，"+info.getText());row.setOnClickListener(v->open(e));group.addView(row,-1,-2);
  }
  if(items.size()>limit)details.addView(h.action("查看全部 "+items.size()+" 份文档",()->{Home.LibraryPanel p=h.new LibraryPanel();p.libraryName=h.chosenBook;p.show();}),-1,-2);
  if(animate)h.appear(details,false);
 }
 TextView mark(String icon,int tone){
  TextView v=h.glyph(icon,"",false,()->{});v.setClickable(false);v.setFocusable(false);v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
  int bg=tone==0?h.tint():tone==1?h.dark()?0xff39435d:0xffdce5ff:h.dark()?0xff533d28:0xffffe4c7;
  int fg=tone==0?h.onTint():tone==1?h.dark()?0xffdce5ff:0xff34476b:h.dark()?0xffffe4c7:0xff6c4014;
  v.setBackground(h.round(bg,15));h.color(v,fg);return v;
 }
 void open(Entry e){
  try{
   if(!workspace.equals(h.intake.workspace())||meta.getBoolean(prefix(e)+"trash",false))return;
   PaperEditor.Document d=PaperEditor.Document.existing(h.composerRoot(),e.id);
   PaperEditor.previewLinked(h,d,0,null);meta.edit().putLong(prefix(e)+"recent",System.currentTimeMillis()).apply();
  }catch(Exception ex){h.msg("无法打开文档，请刷新知识库");}
 }
}
