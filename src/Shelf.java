package studio.paper.workspace;

import android.content.SharedPreferences;
import android.graphics.*;
import android.graphics.drawable.*;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.File;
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
  String name,id,book,parent;final List<String> tags=new ArrayList<>();int order,depth,attachments;long revision;long last;boolean starred;
 }
 Shelf(Home home,String ws,SharedPreferences prefs,JSONArray docs){
  h=home;workspace=ws;meta=prefs;wide=h.wide();details=h.box(1);details.setGravity(Gravity.TOP);
  for(int i=0;i<docs.length();i++){
   JSONObject doc=docs.optJSONObject(i);if(doc==null||doc.optBoolean("pending_review"))continue;
   Entry e=new Entry();e.revision=doc.optLong("revision");e.id=doc.optString("document_id");String k=prefix(e);
   if(meta.getBoolean(k+"trash",false))continue;
   e.book=PaperEditor.Document.libraryName(doc);e.name=meta.getString(k+"name",doc.optString("title","未命名页面"));
   e.attachments=MediaStoreApi.media(doc).length();e.parent=doc.optString("parent_id");e.order=meta.getInt(k+"order",doc.optInt("sort_order"));JSONArray tags=doc.optJSONArray("tags");if(tags!=null)for(int j=0;j<tags.length();j++)e.tags.add(tags.optString(j));
   e.last=meta.getLong(k+"recent",0);e.starred=meta.getBoolean(k+"star",false);
   all.add(e);books.computeIfAbsent(e.book,n->new ArrayList<>()).add(e);
  }
  all.sort((a,b)->Long.compare(b.last,a.last));
  for(Entry e:all)byId.put(e.id,e);
  for(Entry e:all){
   Entry parent=byId.get(e.parent);if(parent==null||!parent.book.equals(e.book)||e==parent)e.parent="";
  }
  for(List<Entry> rows:books.values())rows.sort(Comparator.comparingInt(e->e.order));
 }
 final Map<String,Entry> byId=new HashMap<>();
 final Map<String,List<Entry>> children=new HashMap<>();
 String filter;
 int limit=20;
 String path(Entry e){
  LinkedList<String> names=new LinkedList<>();Set<String> visited=new HashSet<>();
  while(e!=null&&visited.add(e.id)){names.addFirst(e.name);e=byId.get(e.parent);}
  return String.join(" › ",names);
 }
 List<Entry> tree(List<Entry> source){
  return tree(source,filter,children,h.foldedPages);
 }
 static List<Entry> ordered(List<Entry> source){return tree(source,null,new HashMap<>(),Collections.emptySet());}
 static List<Entry> tree(List<Entry> source,String filter,Map<String,List<Entry>> children,Set<String> folded){
  children.clear();ArrayDeque<Entry> stack=new ArrayDeque<>();List<Entry> visible=new ArrayList<>();
  for(Entry e:source){
   if(e.parent.isEmpty()){e.depth=0;stack.addLast(e);}
   else children.computeIfAbsent(e.parent,x->new ArrayList<>()).add(e);
  }
  Set<String> seen=new HashSet<>();
  while(!stack.isEmpty()){
   Entry e=stack.removeFirst();if(!seen.add(e.id))continue;
   if(filter==null||e.tags.contains(filter))visible.add(e);
   if(filter==null&&folded.contains(e.id))continue;
   List<Entry> rows=children.get(e.id);if(rows==null)continue;
   for(int i=rows.size()-1;i>=0;i--){Entry child=rows.get(i);child.depth=e.depth+1;stack.addFirst(child);}
  }
  if(filter!=null)children.clear();
  return visible;
 }
 String prefix(Entry e){return "organize:"+workspace+":pdf-"+e.id+":";}
 static final android.util.LruCache<String,Bitmap> thumbnails=new android.util.LruCache<String,Bitmap>(4096){
  protected int sizeOf(String key,Bitmap value){return Math.max(1,value.getAllocationByteCount()/1024);}
 };
 static final int[] covers={0xffa64e34,0xff3f5a51,0xff344866,0xff735344,0xff65536d,0xff7a633d};
 final List<View> indicators=new ArrayList<>();
 TextView heading(String title){
  TextView v=h.label(title,21);v.setTypeface(h.serif());v.setAccessibilityHeading(true);v.setPadding(0,h.dp(6),0,h.dp(12));return v;
 }
 void manage(String book){manage(book,false);}
 void manage(String book,boolean trash){
  Home.LibraryPanel panel=h.new LibraryPanel();panel.libraryName=book;if(trash)panel.mode=3;panel.show();
 }
 void render(){
  LinearLayout root=h.list;boolean first=root.getChildCount()==0;root.removeAllViews();
  if(h.chosenBook!=null&&!books.containsKey(h.chosenBook))h.chosenBook=null;
  LinearLayout rail=h.box(1);rail.setGravity(Gravity.TOP);h.gap(root,6);
  if(wide){
   LinearLayout panes=h.box(0);panes.setGravity(Gravity.TOP);root.addView(panes,-1,-2);
   panes.addView(rail,h.dp(238),-2);h.gap(panes,26);
   View rule=h.hairline();panes.addView(rule,1,-1);h.gap(panes,28);h.cell(panes,details);
  }else{root.addView(rail,-1,-2);root.addView(details,-1,-2);}
  h.desk=new Desk(this);h.desk.attach(rail);
  LinearLayout top=h.box(0);h.cell(top,heading("知识库"));
  top.addView(h.glyph("plus","新建知识库",false,()->new LibraryMenu(h).create()),h.dp(48),h.dp(48));
  if(!books.isEmpty()){
   TextView total=h.action("全部",()->{h.chosenBook=null;filter=null;limit=20;draw(true);});
   total.setTextSize(14);total.setPadding(h.dp(4),0,0,0);total.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);top.addView(total);
  }
  rail.addView(top,-1,-2);
  if(h.shelfAdd!=null)h.shelfAdd.setVisibility(books.isEmpty()?View.GONE:View.VISIBLE);
  if(books.isEmpty()){empty(wide?details:rail);return;}
  LinearLayout row=h.box(wide?1:0);
  if(wide)rail.addView(row,-1,-2);
  else{HorizontalScrollView scroll=new HorizontalScrollView(h);scroll.setHorizontalScrollBarEnabled(false);scroll.setClipToPadding(false);scroll.addView(row);rail.addView(scroll,-1,-2);}
  for(String name:books.keySet())cover(row,name,books.get(name).size());
  if(wide){
   h.gap(rail,18);TextView create=h.action("＋  添加资料",h::addPaper);h.primary(create);rail.addView(create,-1,-2);
  }else h.gap(rail,16);
  draw(false);if(first)h.appear(root,true);
 }
 void empty(LinearLayout host){
  LinearLayout group=h.box(1);group.setGravity(Gravity.CENTER);group.setPadding(0,h.dp(4),0,h.dp(24));
  FrameLayout art=new FrameLayout(h);art.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
  for(int i=0;i<3;i++){
   int k=i==0?-1:i==1?1:0;
   LinearLayout book=h.box(1);book.setGravity(Gravity.CENTER);book.setBackground(h.round(covers[i==0?1:i==1?5:0],5));book.setElevation(h.dp(3));book.setRotation(k*13);
   TextView emblem=h.label(k==0?"P":"",39);emblem.setTypeface(h.roman());emblem.setTextColor(0xffffedcf);emblem.setGravity(Gravity.CENTER);book.addView(emblem);
   View stripe=new View(h);stripe.setBackgroundColor(0x99ffdfb7);book.addView(stripe,h.dp(32),h.dp(1));
   FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(h.dp(86),h.dp(118),Gravity.CENTER);book.setTranslationX(k*h.dp(48));book.setTranslationY(k==0?-h.dp(5):h.dp(5));art.addView(book,p);
  }
  group.addView(art,-1,h.dp(148));TextView title=heading("还没有资料");title.setGravity(Gravity.CENTER);group.addView(title);
  TextView note=h.label("用页面整理文字、图片和文件",15);note.setTextColor(h.gray());note.setGravity(Gravity.CENTER);group.addView(note);
  h.gap(group,10);TextView start=h.action("添加资料",h::addPaper);h.primary(start);group.addView(start,h.dp(176),-2);
  host.addView(group,-1,-2);h.appear(group,true);
 }
 void cover(LinearLayout parent,String name,int count){
  int n=keys.size();keys.add(name);int tone=covers[n%covers.length];
  LinearLayout tile=h.box(wide?0:1);tile.setGravity(wide?Gravity.CENTER_VERTICAL:Gravity.TOP);
  tile.setPadding(h.dp(5),h.dp(6),h.dp(5),h.dp(6));tile.setFocusable(true);tile.setContentDescription(name+"，"+count+" 个页面");tile.setClickable(true);
  LinearLayout spine=h.box(0);spine.setBackground(h.round(tone,5));spine.setElevation(h.dp(2));spine.setGravity(Gravity.TOP);
  h.gap(spine,wide?4:8);View seam=new View(h);seam.setBackgroundColor(0x50000000);spine.addView(seam,h.dp(1),-1);
  View glint=new View(h);glint.setBackgroundColor(0x33ffffff);spine.addView(glint,h.dp(1),-1);
  LinearLayout face=h.box(1);face.setGravity(Gravity.TOP);face.setPadding(h.dp(wide?5:11),h.dp(wide?8:14),h.dp(7),h.dp(wide?6:12));
  TextView index=h.label(String.format(Locale.ROOT,"%02d",n+1),wide?12:13);index.setTypeface(h.roman());index.setTextColor(0xffffead0);index.setPadding(0,0,0,h.dp(5));face.addView(index);
  View rule=new View(h);rule.setBackgroundColor(0x80ffead0);face.addView(rule,-1,1);
  if(!wide){
   TextView title=h.label(name,18);title.setTypeface(h.serif());title.setPadding(0,h.dp(7),0,0);title.setTextColor(0xfffff9ee);title.setMaxLines(3);title.setEllipsize(android.text.TextUtils.TruncateAt.END);title.setGravity(Gravity.TOP);h.fill(face,title);
   TextView imprint=h.label("Paper",11);imprint.setPadding(0,0,0,0);imprint.setTypeface(h.roman());imprint.setTextColor(0xffffe1bf);face.addView(imprint);
  }
  spine.addView(face,-1,-1);int width=h.dp(wide?44:116);
  tile.addView(spine,width,h.dp(wide?59:Math.max(158,Math.min(215,(int)(154*h.getResources().getConfiguration().fontScale)))));
  LinearLayout caption=h.box(1);caption.setPadding(h.dp(wide?12:1),h.dp(wide?0:8),0,0);
  if(wide){TextView nameView=h.label(name,17);nameView.setTypeface(h.serif());nameView.setPadding(0,0,0,0);nameView.setMaxLines(2);nameView.setEllipsize(android.text.TextUtils.TruncateAt.END);caption.addView(nameView);}
  TextView countView=h.label(count+" 份文档",13);countView.setTextColor(h.gray());countView.setPadding(0,0,0,0);caption.addView(countView);
  if(wide)h.cell(tile,caption);else tile.addView(caption,width,-2);
  indicators.add(tile);
  tile.setOnClickListener(v->{filter=null;limit=20;h.chosenBook=name.equals(h.chosenBook)?null:name;draw(true);});
  tile.setOnLongClickListener(v->{manage(name);return true;});
  if(n>0)h.gap(parent,wide?6:8);parent.addView(tile,wide?-1:-2,-2);
 }
 void draw(boolean animate){
  details.removeAllViews();
  if(h.shelfAdd!=null)h.shelfAdd.setVisibility(wide||h.chosenBook!=null?View.GONE:View.VISIBLE);
  for(int i=0;i<keys.size();i++){View v=indicators.get(i);boolean active=keys.get(i).equals(h.chosenBook);v.setSelected(active);h.touch(v,active?h.tint():0,12);}
  List<Entry> items=h.chosenBook==null?all:books.get(h.chosenBook);
  if(items==null)return;items=tree(items);
  LinearLayout title=h.box(0);
  TextView head=heading(h.chosenBook==null?"全部文档":h.chosenBook);h.truncate(head);h.cell(title,head);
  if(h.chosenBook!=null){
   if(!wide)title.addView(h.glyph("plus","添加资料",false,h::addPaper),h.dp(48),h.dp(48));
   TextView tags=h.action("标签",()->new PageActions(this,h.chosenBook).tags());tags.setTextSize(14);tags.setPadding(h.dp(8),0,h.dp(8),0);title.addView(tags);
  }
  TextView manage=h.action("管理",()->manage(h.chosenBook));manage.setTextSize(14);manage.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);manage.setPadding(0,0,0,0);title.addView(manage);
  details.addView(title,-1,-2);
  if(filter!=null){
   TextView selected=h.action("#"+filter+"   ×",()->{filter=null;draw(true);});
   selected.setContentDescription("清除筛选 · "+filter);h.touch(selected,h.tint(),12);selected.setTextColor(h.onTint());selected.setPadding(h.dp(14),0,h.dp(14),0);
   details.addView(selected,-2,-2);h.gap(details,8);
  }
  if(items.isEmpty()){TextView empty=h.label(filter==null?"暂无页面":"没有匹配的页面",15);empty.setTextColor(h.gray());details.addView(empty);if(filter==null)details.addView(h.action("新建页面",h::newHandout),-1,-2);}
  for(int i=0;i<Math.min(items.size(),limit);i++){
   Entry e=items.get(i);details.addView(h.hairline(),-1,1);
   LinearLayout line=h.box(0);line.setGravity(Gravity.CENTER_VERTICAL);line.setPadding(h.dp(3+Math.min(e.depth,wide?6:3)*(wide?28:12)),h.dp(16),h.dp(2),h.dp(16));h.touch(line,0,8);line.setFocusable(true);
   ImageView thumb=new ImageView(h);thumb.setBackgroundColor(Color.WHITE);thumb.setElevation(h.dp(2));thumb.setScaleType(ImageView.ScaleType.FIT_CENTER);
   line.addView(thumb,h.dp(wide?80:58),h.dp(wide?104:76));h.gap(line,17);thumbnail(thumb,e);
   LinearLayout labels=h.box(1);TextView name=h.label(e.name,18);name.setPadding(0,0,0,0);name.setTypeface(h.serif());name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);labels.addView(name);
   TextView info=h.label((e.starred?"已收藏 · ":"")+e.book+(e.parent.isEmpty()?"":" › "+path(byId.get(e.parent)))+"  ·  PDF"+(e.attachments>0?"  ·  "+e.attachments+" 个附件":"")+(e.tags.isEmpty()?"":" · #"+String.join(" #",e.tags)),13);info.setTextColor(h.gray());h.truncate(info);info.setPadding(0,h.dp(6),0,0);labels.addView(info);
   h.cell(line,labels);line.setContentDescription(e.name+"，"+info.getText());
   if(children.containsKey(e.id)){
    boolean folded=h.foldedPages.contains(e.id);
    TextView arrow=h.action(folded?"›":"⌄",()->{if(!h.foldedPages.add(e.id))h.foldedPages.remove(e.id);draw(true);});
    arrow.setPadding(0,0,0,0);arrow.setTextSize(21);arrow.setContentDescription((folded?"展开":"收起")+e.name);line.addView(arrow,h.dp(48),h.dp(48));
   }
   Runnable actions=()->new PageActions(this,e.book).page(e);
   {
    TextView menu=h.glyph("more","页面操作 · "+e.name,false,actions);
    h.color(menu,h.gray());line.addView(menu,h.dp(48),h.dp(48));
   }
   line.setOnLongClickListener(v->{Home.LibraryPanel p=h.new LibraryPanel();p.multiple=true;p.checked.add("pdf-"+e.id);p.show();return true;});
   line.setOnClickListener(v->{h.shelfOrigin=thumb;open(e);h.shelfOrigin=null;});details.addView(line,-1,-2);
  }
  if(items.size()>limit)details.addView(h.action("显示更多页面",()->{limit+=20;draw(true);}),-1,-2);
  if(animate)h.appear(details,false);
 }
 void thumbnail(ImageView v,Entry e){
  String key=prefix(e)+e.revision;Bitmap cached=thumbnails.get(key);
  if(cached!=null){v.setImageBitmap(cached);return;}
  File root=h.composerRoot();v.post(()->{
   if(!v.isAttachedToWindow()||h.work.isShutdown())return;
   h.work.execute(()->{
    try{
     File file=PaperEditor.Document.existing(root,e.id).currentPdf();
     try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
         PdfRenderer pdf=new PdfRenderer(fd);PdfRenderer.Page page=pdf.openPage(0)){
      float ratio=256f/Math.max(page.getWidth(),page.getHeight());
      Bitmap b=Bitmap.createBitmap(Math.max(1,Math.round(page.getWidth()*ratio)),Math.max(1,Math.round(page.getHeight()*ratio)),Bitmap.Config.ARGB_8888);
      b.eraseColor(Color.WHITE);page.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);thumbnails.put(key,b);
      h.runOnUiThread(()->{if(v.isAttachedToWindow())v.setImageBitmap(b);});
     }
    }catch(Exception ignored){h.runOnUiThread(()->{if(v.isAttachedToWindow())v.setImageResource(android.R.drawable.ic_menu_view);});}
   });
  });
 }
 View sidebar(String current,java.util.function.Consumer<Entry> choose){
  LinearLayout rail=h.box(1);rail.setPadding(h.dp(16),h.dp(18),h.dp(12),h.dp(24));rail.setGravity(Gravity.TOP);
  TextView word=h.label("Paper",26);word.setTypeface(h.roman());rail.addView(word,-1,-2);
  for(Map.Entry<String,List<Entry>> section:books.entrySet()){
   TextView caption=h.label(section.getKey(),16);caption.setTypeface(h.serif());caption.setTextColor(h.gray());caption.setAccessibilityHeading(true);
   rail.addView(caption,-1,-2);
   for(Entry e:ordered(section.getValue())){
    boolean selected=e.id.equals(current);
    TextView item=h.action((e.depth>6?"第 "+(e.depth+1)+" 层 · ":e.depth>0?"↳ ":"")+e.name,()->{if(!selected)choose.accept(e);});
    item.setContentDescription(e.name+"，第 "+(e.depth+1)+" 层");
    item.setPaddingRelative(h.dp(12+Math.min(6,e.depth)*14),0,h.dp(8),0);item.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);item.setTextSize(15);item.setMaxLines(2);
    item.setEllipsize(android.text.TextUtils.TruncateAt.END);item.setSelected(selected);
    item.setTextColor(selected?h.onTint():h.ink());h.touch(item,selected?h.tint():0,10);rail.addView(item,-1,-2);
   }
   h.gap(rail,12);
  }
  ScrollView scroll=h.scrollForm(rail);scroll.setBackgroundColor(h.surface());return scroll;
 }
 void open(Entry e){openAt(e,-1);}
 void openAt(Entry e,int requested){
  try{
   if(!workspace.equals(h.intake.workspace())||meta.getBoolean(prefix(e)+"trash",false))return;
   PaperEditor.Document d=PaperEditor.Document.existing(h.composerRoot(),e.id);
   PaperEditor.previewLinked(h,d,requested<0?h.prefs.getInt("position:"+d.directory.getAbsolutePath(),0):requested,null);meta.edit().putLong(prefix(e)+"recent",System.currentTimeMillis()).apply();
  }catch(Exception ex){h.msg("无法打开文档，请刷新知识库");}
 }
}
