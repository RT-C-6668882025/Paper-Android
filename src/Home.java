package studio.paper.workspace;
import android.app.*;
import android.os.*;
import android.content.*;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.database.Cursor;
import android.view.*;
import android.widget.*;
import android.graphics.*;
import android.graphics.pdf.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public class Home extends Chrome {
 final ExecutorService work=Executors.newSingleThreadExecutor();
 SharedPreferences prefs;
 ContentResolver cr;
 int version,page,count;
 Uri root,current;
 LinearLayout list,readerRow,tabletReviewPane;
 boolean tabletReviewOpen;String tabletReviewId,tabletPendingText;
 String title;
 File copy; PaperIntake intake; final String session=UUID.randomUUID().toString();

 LinearLayout screen(){return screen(false);}
 LinearLayout screen(boolean sameDocumentNavigation){if(!sameDocumentNavigation||!documentGrant||mcp==null)stopShare();
  pageText=null;readerRow=null;tabletReviewPane=null;version++;LinearLayout l=box(1);l.setBackgroundColor(bg());l.setPadding(0,dp(4),0,dp(6));setContentView(l);return l;
 }
 void msg(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
 public void onCreate(Bundle b){
  super.onCreate(b);requestWindowFeature(Window.FEATURE_NO_TITLE);com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(getApplicationContext());prefs=getSharedPreferences("paper",0);cr=getContentResolver();intake=new PaperIntake(this);
  getWindow().setStatusBarColor(bg());getWindow().setNavigationBarColor(bg());getWindow().getDecorView().setSystemUiVisibility(dark()?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);home();
 }
 String name(Uri u){
  try(Cursor c=cr.query(u,new String[]{"_display_name"},null,null,null)){
   if(c!=null&&c.moveToFirst()&&c.getString(0)!=null)return c.getString(0);
  }catch(Exception ignored){}String last=u.getLastPathSegment();return last==null?"文档":last;
 }
 void welcome(LinearLayout panel){
  TextView folder=label("选择工作区",20);folder.setGravity(Gravity.CENTER);panel.addView(folder,-1,-2);
  TextView sub=label("选择本机或云盘文件夹，\n导入会保留受管副本，占用本机空间。",15);sub.setGravity(Gravity.CENTER);sub.setTextColor(gray());panel.addView(sub,-1,-2);gap(panel,14);
  TextView pick=action("选择文件夹",()->pick(1));primary(pick);panel.addView(pick,-1,-2);
 }
 TextView buildLabel;
 PageText pageText;
 void home(){
  tabletReviewOpen=false;tabletReviewId=null;tabletPendingText=null;
  if(intake!=null)intake.clearDocument();current=null;hidden=false;preview=null;board=null;undo.clear();redo.clear();dirty=false;select=false;zoomPage=-1;
  String key=prefs.getString("root","");root=key.isEmpty()?null:Uri.parse(key);
  LinearLayout l=screen();int token=version;
  LinearLayout top=box(0);TextView head=label(root==null?"纸页":prefs.getString("name"+root,"工作区"),31);truncate(head);cell(top,head);
  try{
   android.content.pm.PackageInfo pkg=getPackageManager().getPackageInfo(getPackageName(),0);
   buildLabel=label("v"+pkg.versionName+" · "+pkg.getLongVersionCode(),13);
   buildLabel.setTextColor(gray());buildLabel.setSingleLine();buildLabel.setPadding(dp(5),0,dp(10),0);
   buildLabel.setVisibility(View.GONE);top.addView(buildLabel);
  }catch(android.content.pm.PackageManager.NameNotFoundException impossible){throw new IllegalStateException(impossible);}
  TextView choose=glyph("folder","切换工作区",false,this::spaces);color(choose,blue());touch(choose,sheet(),24);top.addView(choose);top.addView(glyph("more","更多",false,()->popup("纸页 0.6.2",new String[]{"备份 / 恢复","连接 AI"},i->{if(i==0)backupMenu();else libraryGrant(composerRoot());})));narrow(l,top,720,12);
  ScrollView sc=new ScrollView(this);sc.setFillViewport(true);LinearLayout content=box(1);content.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);sc.addView(content);list=box(1);list.setGravity(Gravity.TOP);narrow(content,list,720,18);fill(l,sc);
  LinearLayout bar=dock(l);cell(bar,action("知识库",this::knowledge));
  TextView add=action("＋",()->popup("添加",new String[]{"打开文件","批量导入","新建空白 PDF","新建 Markdown 讲义"},i->{if(i==0)pick(2);else if(i==1)pickBatch();else if(i==2)create();else openComposer("新讲义","");}));
  add.setTextSize(24);add.setContentDescription("打开或新建");primary(add);bar.addView(add,dp(58),dp(50));
  if(root==null){
   LinearLayout panel=box(1);panel.setPadding(dp(20),dp(24),dp(20),dp(20));panel.setBackground(round(sheet(),24));welcome(panel);gap(list,20);list.addView(panel,-1,-2);return;
  }
  list.addView(label("正在读取文件…",14));Uri tree=root;
  work.execute(()->{
   try{
    String id=DocumentsContract.getTreeDocumentId(tree);
    String title=name(DocumentsContract.buildDocumentUriUsingTree(tree,id));
    ArrayList<Entry> rows=new ArrayList<>();
    try(Cursor c=cr.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree,id),new String[]{"document_id","_display_name","mime_type","last_modified"},null,null,null)){
     if(c==null)throw new IOException();
     while(c.moveToNext()){
      String n=c.getString(1);
      if(n!=null&&!PaperSourceView.mime(c.getString(2),n).isEmpty())
       rows.add(new Entry(DocumentsContract.buildDocumentUriUsingTree(tree,c.getString(0)),n,c.getLong(3)));
     }
    }
    rows.sort((a,b)->Long.compare(b.time,a.time));
    runOnUiThread(()->{
     if(token!=version)return;head.setText(title);prefs.edit().putString("name"+tree,title).apply();
     TextView sub=label(rows.size()+" 份图文 · 最近修改",14);sub.setTextColor(gray());list.removeAllViews();list.addView(sub);
     if(rows.isEmpty())list.addView(label("还没有 PDF，点下方「新建」开始。",16));
     LinearLayout group=box(1);group.setBackground(round(sheet(),20));list.addView(group,-1,-2);
     for(Entry e:rows){
      LinearLayout line=box(0);line.setPadding(dp(14),dp(9),dp(10),dp(9));touch(line,0,18);line.setOnClickListener(v->open(e.u));
      TextView badge=label("PDF",11);badge.setTextColor(blue());badge.setBackground(round(tint(),9));badge.setPadding(0,0,0,0);badge.setGravity(Gravity.CENTER);line.addView(badge,dp(40),dp(50));
      LinearLayout file=box(1);TextView name=label(e.n,16);truncate(name);name.setPadding(dp(12),0,0,0);file.addView(name);
      TextView date=label(e.time>0?android.text.format.DateFormat.format("yyyy/M/d  HH:mm",e.time).toString():"PDF 文档",12);date.setTextColor(gray());date.setPadding(dp(12),dp(4),0,0);file.addView(date);cell(line,file);
      TextView chevron=label("›",20);chevron.setTextColor(gray());line.addView(chevron);group.addView(line,-1,-2);
     }
    });
   }catch(Exception e){runOnUiThread(()->{if(token==version){list.removeAllViews();list.addView(action("读取失败，重新授权文件夹",()->pick(1)));}});}
  });
 }
 static class Entry{Uri u;String n;long time;Entry(Uri u,String n,long time){this.u=u;this.n=n;this.time=time;}}
 void spaces(){
  ArrayList<String> ids=new ArrayList<>(prefs.getStringSet("trees",Collections.emptySet()));
  ArrayList<String> names=new ArrayList<>();
  for(String id:ids)names.add(prefs.getString("name"+id,"文件夹")+" · "+Uri.parse(id).getAuthority());
  ArrayList<String> restored=new ArrayList<>(prefs.getStringSet("restored_workspaces",Collections.emptySet()));Collections.sort(restored);
  names.add("本机默认工作区");for(String ws:restored)names.add("恢复工作区 "+ws.substring(0,8));names.add("＋ 选择其他文件夹");
  popup("工作区",names.toArray(new String[0]),i->{
   if(i<ids.size()){prefs.edit().putString("root",ids.get(i)).apply();home();}
   else if(i==ids.size()){prefs.edit().remove("root").putString("managed_ws","local").apply();home();}
   else if(i<ids.size()+1+restored.size()){prefs.edit().remove("root").putString("managed_ws",restored.get(i-ids.size()-1)).apply();home();}
   else pick(1);
  });
 }
 void pick(int code){
  Intent i=new Intent(code==1?Intent.ACTION_OPEN_DOCUMENT_TREE:code==2?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT);
  if(code!=1)i.addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf");
  if(code==2)i.setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/pdf","image/*","text/plain","text/markdown"});
  if(code==3)i.putExtra(Intent.EXTRA_TITLE,"笔记.pdf");
  i.addFlags(67);try{startActivityForResult(i,code);}catch(Exception ex){msg("未找到系统文件选择器");}
 }
 protected void onActivityResult(int code,int result,Intent data){
  super.onActivityResult(code,result,data);
  if(PaperEditor.handleActivityResult(this,code,result,data))return;
  if(code==8&&result==RESULT_OK&&data!=null){ArrayList<Uri> uris=new ArrayList<>();android.content.ClipData clips=data.getClipData();if(clips!=null)for(int i=0;i<clips.getItemCount();i++)uris.add(clips.getItemAt(i).getUri());else if(data.getData()!=null)uris.add(data.getData());importBatch(uris);return;}
  if(result!=RESULT_OK||data==null||data.getData()==null)return;
  Uri u=data.getData();if(code==11){try{cr.takePersistableUriPermission(u,data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION));if(pendingSyncDoc!=null){prefs.edit().putString("paper_sync_tree:"+pendingSyncDoc.id,u.toString()).apply();syncComposer(pendingSyncDoc,pendingSyncKind,u);pendingSyncDoc=null;}}catch(Exception ex){msg("未取得长期文件夹授权，未同步");}return;}if(code==4){save(u);return;}if(code==5){photo(u);return;}if(code==9){exportBackup(u);return;}if(code==10){restoreBackup(u);return;}if(code==7){PaperEditor.Document doc=editorExport;String kind=editorKind;if(doc!=null)work.execute(()->{try(OutputStream out=cr.openOutputStream(u,"wt")){if("bundle".equals(kind))doc.exportBundle(out);else try(InputStream in=new FileInputStream("md".equals(kind)?doc.currentMd():doc.currentPdf())){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}runOnUiThread(()->msg("讲义已导出"));}catch(Exception ex){runOnUiThread(()->msg("导出失败"));}});return;}
  if(code==1){
   try{cr.takePersistableUriPermission(u,data.getFlags()&3);}catch(Exception e){msg("此位置不能长期授权，请单独打开 PDF");return;}
   Set<String> ids=new HashSet<>(prefs.getStringSet("trees",Collections.emptySet()));ids.add(u.toString());
   prefs.edit().putStringSet("trees",ids).putString("root",u.toString()).apply();home();
  }else if(code==2)open(u);else if(code==3)blank(u,null);
 }
 void backupMenu(){
  new AlertDialog.Builder(this).setTitle("工作区备份与恢复").setMessage("保存原件、识别、来源、知识库、讲义文件及笔迹。恢复创建独立本机工作区，不覆盖现有记录。")
   .setPositiveButton("导出",(d,i)->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE,"Paper-workspace.zip"),9))
   .setNeutralButton("恢复",(d,i)->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip"),10))
   .setNegativeButton("取消",null).show();
 }
 void exportBackup(Uri dest){
  String ws=intake.workspace();work.execute(()->{File archive=new File(getCacheDir(),"paper-backup-"+UUID.randomUUID()+".zip");try{
   intake.store.exportWorkspace(ws,archive);
   try(InputStream in=new FileInputStream(archive);OutputStream out=cr.openOutputStream(dest,"wt")){byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);}
   runOnUiThread(()->msg("工作区备份已导出"));
  }catch(Exception e){runOnUiThread(()->msg("备份失败："+PaperStore.userError(e)));}finally{archive.delete();}});
 }
 void restoreBackup(Uri src){
  new AlertDialog.Builder(this).setTitle("恢复为新的独立工作区").setMessage("验证备份摘要后再恢复，不覆盖当前或其他工作区。").setNegativeButton("取消",null).setPositiveButton("恢复",(d,i)->{
   String ws=UUID.randomUUID().toString();work.execute(()->{File archive=null;try{
    archive=File.createTempFile("paper-restore-",".zip",getCacheDir());
    try(InputStream in=cr.openInputStream(src);OutputStream out=new FileOutputStream(archive)){
     byte[] buf=new byte[65536];int n;long total=0;while((n=in.read(buf))!=-1){total+=n;if(total>1024L*1024*1024)throw new IOException("备份过大");out.write(buf,0,n);}
    }
    intake.store.restoreWorkspace(archive,ws);
    runOnUiThread(()->{Set<String> list=new HashSet<>(prefs.getStringSet("restored_workspaces",Collections.emptySet()));list.add(ws);prefs.edit().putStringSet("restored_workspaces",list).putString("managed_ws",ws).remove("root").apply();home();msg("恢复成功，已切换到新工作区");});
   }catch(Exception e){runOnUiThread(()->msg("恢复失败："+PaperStore.userError(e)));}finally{if(archive!=null)archive.delete();}});
  }).show();
 }
 void pickBatch(){
  Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/pdf","image/*","text/plain","text/markdown"}).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
  i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivityForResult(i,8);
 }
 void importBatch(List<Uri> uris){
  if(uris.isEmpty())return;String ws=intake.workspace();int token=version;
  msg("开始导入 "+uris.size()+" 份资料");
  work.execute(()->{
   int ok=0,reused=0;ArrayList<String> errors=new ArrayList<>();
   for(Uri uri:uris){File raw=null,view=null;String name=name(uri);try{
    raw=File.createTempFile("batch-import-",".data",getCacheDir());
    try(InputStream input=cr.openInputStream(uri);OutputStream out=new FileOutputStream(raw)){byte[] buf=new byte[65536];int n;while((n=input.read(buf))!=-1)out.write(buf,0,n);}
    String mime=PaperSourceView.mime(cr.getType(uri),name);view=PaperSourceView.pdf(this,raw,mime);
    int pages;try(PdfRenderer reader=reader(view)){pages=reader.getPageCount();}
    org.json.JSONObject v=intake.store.importSource(ws,uri.toString(),name,mime,pages,raw);intake.displayFile(v,view);if(v.optBoolean("reused"))reused++;ok++;
   }catch(Exception e){errors.add(name+"："+PaperStore.userError(e));}
   finally{if(view!=null&&!view.equals(raw))view.delete();if(raw!=null)raw.delete();}
   }
   final String report="成功 "+ok+"/"+uris.size()+"（复用 "+reused+" 份已有原件）"+(errors.isEmpty()?"":"\n"+android.text.TextUtils.join("\n",errors));
   runOnUiThread(()->{if(version==token) new AlertDialog.Builder(this).setTitle("导入结果").setMessage(report).setPositiveButton("查看原件",(d,i)->managedList()).setNegativeButton("关闭",null).show();});
  });
 }
 void managedList(){new LibraryPanel(2).show();}
 final class LibraryPanel {
  final int section;
  String libraryName=null;
  LibraryPanel(int s){section=s;}
  final String[] sections={"已入库","待确认","原件","摘录"};
  final HashMap<String,String> contents=new HashMap<>();
  void go(int s){dialog.dismiss();if(s==3)notesLibrary();else new LibraryPanel(s).show();}
  final String prefix="organize:"+intake.workspace()+":";
  final SharedPreferences meta=getSharedPreferences("paper_library",MODE_PRIVATE);
  final ArrayList<String> ids=new ArrayList<>();
  final HashMap<String,org.json.JSONObject> docs=new HashMap<>();
  final LinkedHashSet<String> checked=new LinkedHashSet<>();
  final String[] filters={"全部","收藏","最近打开","回收站","文件夹"};
  final String[] orders={"导入顺序","名称","页数","最近打开"};
  String folder="";int mode,order;boolean multiple;
  Dialog dialog;LinearLayout rows,bar;EditText search;TextView filter,sort,selectMany;
  String key(String id,String prop){return prefix+id+":"+prop;}
  String nameOf(String id){return meta.getString(key(id,"name"),docs.get(id).optString("name"));}
  String path(String id){return meta.getString(key(id,"path"),"");}
  boolean flag(String id,String prop){return meta.getBoolean(key(id,prop),false);}
  long recent(String id){return meta.getLong(key(id,"recent"),0);}
  TreeSet<String> folders(){return new TreeSet<>(meta.getStringSet(prefix+"dirs",Collections.emptySet()));}
  void show(){
   try{
    if(section!=2){
     org.json.JSONArray files;
     synchronized(PaperEditor.class){files=PaperEditor.Document.scan(composerRoot(),true);}
     for(int i=0;i<files.length();i++){
      org.json.JSONObject item=files.getJSONObject(i);if(item.optBoolean("pending_review")!=(section==1))continue;
      String docId=item.getString("document_id"),id="pdf-"+docId;
      org.json.JSONArray layout=item.optJSONArray("layout");int pages=1;
      if(layout!=null)for(int j=0;j<layout.length();j++)pages=Math.max(pages,1+layout.getJSONObject(j).optInt("page"));
      contents.put(id,PaperEditor.Document.toMarkdown(item.getJSONArray("blocks")).toLowerCase(Locale.ROOT));
      ids.add(id);docs.put(id,new org.json.JSONObject().put("version_id",id).put("doc",docId).put("library",PaperEditor.Document.libraryName(item)).put("name",item.optString("title","未命名")).put("page_count",pages).put("rev",item.optLong("revision")));
     }
    }else{
    org.json.JSONArray versions=intake.store.listVersions(intake.workspace());
    for(int i=0;i<versions.length();i++){
     org.json.JSONObject v=versions.getJSONObject(i);String id=v.getString("version_id");
     ids.add(id);docs.put(id,v);
    }
    }
    for(String alias:meta.getStringSet(prefix+"copies",Collections.emptySet())){
     String origin=meta.getString(key(alias,"origin"),"");if(docs.containsKey(origin)&&!flag(origin,"trash")){ids.add(alias);docs.put(alias,docs.get(origin));}
    }
   }catch(Exception e){msg("读取资料库失败");return;}
   dialog=new Dialog(Home.this);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
   LinearLayout layout=box(1);layout.setBackgroundColor(bg());layout.setPadding(dp(10),dp(6),dp(10),dp(6));
   LinearLayout top=box(0);top.addView(glyph("back","返回",false,dialog::dismiss));cell(top,label("知识库",22));top.addView(action("连接 AI",()->libraryGrant(composerRoot(),libraryName)));
   selectMany=action("多选",()->{multiple=!multiple;checked.clear();refresh();});top.addView(selectMany);
   top.addView(glyph("more","知识库菜单",false,()->popup("知识库",new String[]{"批量导入","新建文件夹","备份 / 恢复"},i->{
    if(i==1)newFolder();else{dialog.dismiss();if(i==0)pickBatch();else backupMenu();}
   })));layout.addView(top);
   LinearLayout tabs=box(0);
   for(int j=0;j<sections.length;j++){final int k=j;TextView tab=action(sections[j],()->{if(k!=section)go(k);});tab.setPadding(0,0,0,0);tab.setTextSize(14);if(j==section){touch(tab,tint(),16);tab.setTypeface(Typeface.DEFAULT_BOLD);tab.setSelected(true);}else tab.setTextColor(gray());cell(tabs,tab);}
   layout.addView(tabs);gap(layout,8);
   search=new EditText(Home.this);search.setHint(section==2?"搜索标题或文件夹":"搜索标题、正文或文件夹");search.setSingleLine();search.setTextSize(16);search.setBackground(round(sheet(),16));search.setPadding(dp(14),0,dp(10),0);layout.addView(search,-1,dp(48));
   LinearLayout options=box(0);filter=action("全部",()->popup("查看",filters,i->{mode=i;folder="";checked.clear();order=i==2?3:0;refresh();}));
   truncate(filter);cell(options,filter);sort=action("排序",()->popup("排序",orders,i->{order=i;refresh();}));options.addView(sort);layout.addView(options);
   ScrollView sc=new ScrollView(Home.this);rows=box(1);rows.setGravity(Gravity.TOP);sc.addView(rows);fill(layout,sc);
   bar=box(0);layout.addView(bar);
   search.addTextChangedListener(new android.text.TextWatcher(){
    public void beforeTextChanged(CharSequence s,int a,int b,int c){}
    public void onTextChanged(CharSequence s,int a,int b,int c){}
    public void afterTextChanged(android.text.Editable s){checked.clear();refresh();}
   });
   dialog.setContentView(layout);dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
   dialog.show();dialog.getWindow().setLayout(-1,-1);refresh();
  }
  void newFolder(){
   prompt("新建文件夹","",s->{
    if(s.contains("/")||s.equals(".")||s.equals("..")){msg("请输入单个文件夹名称");return;}
    String dir=(mode==4?folder:"")+"/"+s;TreeSet<String> dirs=folders();
    if(!dirs.add(dir)){msg("已有同名文件夹");return;}
    meta.edit().putStringSet(prefix+"dirs",dirs).apply();mode=4;folder=dir;checked.clear();search.setText("");refresh();
   });
  }
  void prompt(String title,String initial,java.util.function.Consumer<String> callback){
   EditText field=new EditText(Home.this);field.setSingleLine();field.setText(initial);field.selectAll();
   new AlertDialog.Builder(Home.this).setTitle(title).setView(field).setNegativeButton("取消",null).setPositiveButton("确定",(d,i)->{
    String s=field.getText().toString().trim();if(!s.isEmpty())callback.accept(s);else msg("名称不能为空");
   }).show();
  }
  void refresh(){
   rows.removeAllViews();bar.removeAllViews();selectMany.setText(multiple?"完成":"多选");
   filter.setText((mode==4&&!folder.isEmpty()?folder:filters[mode])+" ▾");sort.setText(orders[order]+" ▾");
   String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);
   if(section==0){
    if(libraryName!=null)rows.addView(action("‹  全部知识库   /   "+libraryName,()->{libraryName=null;checked.clear();refresh();}));
    else if(!multiple&&mode==0&&q.isEmpty()){
     TreeMap<String,Integer> groups=new TreeMap<>();
     for(String id:ids)if(!flag(id,"trash")&&!id.startsWith("link-")){
      String name=docs.get(id).optString("library");groups.put(name,groups.getOrDefault(name,0)+1);
     }
     if(!groups.isEmpty()){
      for(String name:groups.keySet()){
       TextView t=action(name+"    ·    "+groups.get(name)+" 份 PDF   ›",()->{libraryName=name;checked.clear();refresh();});
       t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);touch(t,sheet(),16);gap(rows,8);rows.addView(t,-1,-2);
      }
      return;
     }
    }
   }
   if(mode==4){
    if(!folder.isEmpty())rows.addView(action("↑ 上一级",()->{folder=folder.substring(0,folder.lastIndexOf('/'));checked.clear();refresh();}));
    for(String dir:folders())if(dir.substring(0,dir.lastIndexOf('/')).equals(folder)){
     TextView t=action("▸  "+dir.substring(dir.lastIndexOf('/')+1),()->{folder=dir;checked.clear();refresh();});t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);rows.addView(t,-1,-2);
    }
   }
   ArrayList<String> shown=new ArrayList<>();
   for(String id:ids){
    org.json.JSONObject v=docs.get(id);
    if(libraryName!=null&&!libraryName.equals(v.optString("library")))continue;
    if(!id.equals(v.optString("version_id"))&&flag(v.optString("version_id"),"trash"))continue;
    if(flag(id,"trash")!=(mode==3)||mode==1&&!flag(id,"star")||mode==2&&recent(id)==0||mode==4&&!folder.equals(path(id)))continue;
    if((nameOf(id)+" "+v.optString("name")+" "+v.optString("library")+" "+path(id)).toLowerCase(Locale.ROOT).contains(q)||contents.getOrDefault(v.optString("version_id"),"").contains(q))shown.add(id);
   }
   if(order==1)shown.sort((a,b)->nameOf(a).compareToIgnoreCase(nameOf(b)));
   if(order==2)shown.sort((a,b)->Integer.compare(docs.get(b).optInt("page_count"),docs.get(a).optInt("page_count")));
   if(order==3)shown.sort((a,b)->Long.compare(recent(b),recent(a)));
   if(shown.isEmpty())rows.addView(label(ids.isEmpty()?(section==0?"核对生成的 PDF，点「确认 PDF」并命名知识库。":section==1?"暂无待确认的 PDF":"还没有原件，点右上角「更多」批量导入。"):"没有符合条件的内容",15));
   for(String id:shown){
    LinearLayout line=box(0);touch(line,checked.contains(id)?tint():sheet(),14);
    LinearLayout info=box(1);TextView n=label((multiple?(checked.contains(id)?"☑  ":"☐  "):"")+(flag(id,"star")?"★  ":"")+nameOf(id),16);truncate(n);info.addView(n);
    org.json.JSONObject v=docs.get(id);String hash=v.optString("sha256");
    TextView details=label(v.optInt("page_count")+" 页 · "+(section==2?hash.substring(0,Math.min(8,hash.length())):(section==0?v.optString("library"):"待确认")+"  ·  版本 "+v.optLong("rev"))+(path(id).isEmpty()?"":" · "+path(id)),12);
    details.setTextColor(gray());details.setPadding(dp(12),0,dp(10),dp(8));truncate(details);info.addView(details);cell(line,info);
    line.setOnClickListener(vw->{if(multiple){if(!checked.add(id))checked.remove(id);refresh();}else if(mode==3)manage(Collections.singletonList(id));else openItem(id);});
    line.setOnLongClickListener(vw->{multiple=true;checked.add(id);refresh();return true;});
    if(!multiple)line.addView(glyph("more","管理 "+nameOf(id),false,()->manage(Collections.singletonList(id))));
    rows.addView(line,-1,-2);gap(rows,4);
   }
   if(multiple){
    cell(bar,action("全选",()->{checked.addAll(shown);refresh();}));
    cell(bar,action("管理 ("+checked.size()+")",()->{if(!checked.isEmpty())manage(new ArrayList<>(checked));}));
   }
  }
  void openItem(String id){
   try{org.json.JSONObject v=docs.get(id);
    if(section!=2){
     PaperEditor.Document doc=PaperEditor.Document.existing(composerRoot(),v.getString("doc"));
     PaperEditor.previewLinked(Home.this,doc,0,null);meta.edit().putLong(key(id,"recent"),System.currentTimeMillis()).apply();dialog.dismiss();return;
    }
    org.json.JSONObject anchor=new org.json.JSONObject().put("version_id",v.getString("version_id")).put("page",0).put("rects","[]");
    meta.edit().putLong(key(id,"recent"),System.currentTimeMillis()).apply();dialog.dismiss();openSourceAnchor(anchor);
   }catch(Exception e){msg("资料打不开");}
  }
  void manage(java.util.List<String> targets){
   String first=targets.get(0);boolean single=targets.size()==1;
   boolean starred=true;for(String id:targets)if(!flag(id,"star"))starred=false;
   final boolean addStar=!starred;
   ArrayList<String> menu=new ArrayList<>();
   if(mode==3)menu.add("恢复");else{
    if(single)menu.add("重命名");menu.add(addStar?"收藏":"取消收藏");menu.add("移动到");menu.add("复制引用到");if(single&&section==2)menu.add("查看来源");if(single&&section==1)menu.add("编辑全文");menu.add("移入回收站");
   }
   popup(single?nameOf(first):"已选 "+targets.size()+" 项",menu.toArray(new String[0]),i->{
    String op=menu.get(i);
    if(op.equals("编辑全文")){try{PaperEditor.Document d=PaperEditor.Document.existing(composerRoot(),docs.get(first).getString("doc"));dialog.dismiss();PaperEditor.openDocument(Home.this,d,()->{},Home.this::exportComposer,Home.this::showComposerSources);}catch(Exception e){msg("打开草稿失败");}return;}
    if(op.equals("查看来源")){org.json.JSONObject v=docs.get(first);new AlertDialog.Builder(Home.this).setTitle("原件版本").setMessage(v.optString("name")+"\n"+v.optString("sha256")).setPositiveButton("打开原件",(d,j)->openItem(first)).setNegativeButton("关闭",null).show();return;}
    if(op.equals("重命名")){prompt("修改显示名称",nameOf(first),s->{meta.edit().putString(key(first,"name"),s).apply();refresh();});return;}
    if(op.endsWith("到")){
     ArrayList<String> dirs=new ArrayList<>(folders());dirs.add(0,"根目录");
     popup(op,dirs.toArray(new String[0]),j->{
      String dest=j==0?"":dirs.get(j);SharedPreferences.Editor edit=meta.edit();
      Set<String> aliases=new HashSet<>(meta.getStringSet(prefix+"copies",Collections.emptySet()));
      for(String source:targets){
       String id=source;
       if(op.startsWith("复制")){
        id="link-"+UUID.randomUUID();aliases.add(id);ids.add(id);docs.put(id,docs.get(source));
        edit.putString(key(id,"origin"),docs.get(source).optString("version_id")).putString(key(id,"name"),nameOf(source)+" 副本");
       }
       edit.putString(key(id,"path"),dest);
      }
      edit.putStringSet(prefix+"copies",aliases).apply();checked.clear();refresh();msg("已保存到"+dirs.get(j));
     });return;
    }
    SharedPreferences.Editor edit=meta.edit();
    for(String id:targets)if(op.endsWith("收藏"))edit.putBoolean(key(id,"star"),addStar);else edit.putBoolean(key(id,"trash"),mode!=3);
    edit.apply();checked.clear();refresh();
   });
  }
 }
 void create(){
  if(root==null){pick(3);return;}
  EditText field=new EditText(this);field.setHint("文件名");field.setSingleLine();
  new AlertDialog.Builder(this).setTitle("新建空白 PDF").setView(field).setNegativeButton("取消",null)
   .setPositiveButton("创建",(d,i)->{
    String n=field.getText().toString().trim();if(n.isEmpty())n="笔记";
    blank(root,n.toLowerCase(Locale.ROOT).endsWith(".pdf")?n:n+".pdf");
   }).show();
 }
 void blank(Uri dest,String file){
  int token=version;
  work.execute(()->{
   PdfDocument doc=new PdfDocument();try{
    Uri u=file==null?dest:DocumentsContract.createDocument(cr,DocumentsContract.buildDocumentUriUsingTree(dest,DocumentsContract.getTreeDocumentId(dest)),"application/pdf",file);
    if(u==null)throw new IOException();
    PdfDocument.Page p=doc.startPage(new PdfDocument.PageInfo.Builder(595,842,1).create());p.getCanvas().drawColor(Color.WHITE);doc.finishPage(p);
    try(OutputStream out=cr.openOutputStream(u,"w")){doc.writeTo(out);}
    runOnUiThread(()->{if(token==version)open(u);});
   }catch(Exception e){runOnUiThread(()->msg("创建失败，请检查文件夹写入权限")); }finally{doc.close();}
  });
 }
 void open(Uri u){
  closeTabletReview();
  intake.clearDocument();current=u;LinearLayout l=screen();int token=version;l.addView(action("‹ 工作区",this::home));l.addView(label("正在打开资料…",18));l.addView(label("导入会保留受管原件副本，占用本机空间。",14));
  work.execute(()->{
   try{
    File f=File.createTempFile("import",".pdf",getCacheDir());temps.add(f);
    try(InputStream in=cr.openInputStream(u);OutputStream out=new FileOutputStream(f)){
     byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
    }
    String n=name(u);String mime=PaperSourceView.mime(cr.getType(u),n);
    File view=PaperSourceView.pdf(this,f,mime);if(!view.equals(f))temps.add(view);
    try(PdfRenderer pdf=reader(view)){
     int pages=pdf.getPageCount();if(pages<1)throw new IOException();
     org.json.JSONObject v=intake.preserve(u,n,mime,f,pages);File rendered=intake.displayFile(v,view);final int stablePages=v.getInt("page_count");
     runOnUiThread(()->{
      if(version!=token)return;
      try{intake.bind(v);getSharedPreferences("paper_library",MODE_PRIVATE).edit().putLong("organize:"+intake.workspace()+":"+intake.versionId+":recent",System.currentTimeMillis()).apply();intake.original=rendered;copy=rendered;title=n;count=stablePages;page=Math.min(count-1,prefs.getInt("pos"+u,0));render();if(v.optBoolean("reused"))msg("已复用相同原件版本");}catch(Exception e){home();msg(PaperStore.userError(e));}
     });
    }
   }catch(Exception e){runOnUiThread(()->{if(token==version){home();msg(PaperStore.userError(e));}});}
  });
 }
 PdfRenderer reader(File f)throws IOException{return new PdfRenderer(ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY));}
 Board board;
 TextView backStep,nextStep;
 File background;
 boolean select,busy,hidden;
 final ArrayDeque<File> redo=new ArrayDeque<>();
 LinearLayout header,footer;
 View pageBar,recognitionRow;
 boolean tabletReviewAvailable(){android.content.res.Configuration c=getResources().getConfiguration();return tabletReviewPane!=null&&c.smallestScreenWidthDp>=600&&c.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE&&c.screenWidthDp>=720;}
 void setTabletReviewVisible(){if(pageText!=null)pageText.sync();if(tabletReviewPane!=null)tabletReviewPane.setVisibility(tabletReviewOpen&&!hidden&&tabletReviewAvailable()?View.VISIBLE:View.GONE);}
 @Override public void onConfigurationChanged(android.content.res.Configuration cfg){super.onConfigurationChanged(cfg);if(pageText!=null)pageText.resize();setTabletReviewVisible();if(tabletReviewOpen&&tabletReviewAvailable()&&tabletReviewPane.getChildCount()==0)intake.populateTabletReview();}
 void closeTabletReview(){tabletReviewOpen=false;tabletReviewId=null;tabletPendingText=null;setTabletReviewVisible();}

 int zoomPage=-1;
 void toggleBars(){
  hidden=!hidden;int v=hidden?View.GONE:View.VISIBLE;
  header.setVisibility(v);footer.setVisibility(expandedTools&&!intake.enabled?v:View.GONE);pageBar.setVisibility(v);if(recognitionRow!=null)recognitionRow.setVisibility(v);setTabletReviewVisible();
 }
 void turn(int delta){
  if(busy||page+delta<0||page+delta>=count)return;
  page+=delta;render();
 }
 void historyStyle(){
  if(backStep==null||board==null)return;
  boolean a=editing?!board.strokes.isEmpty():!undo.isEmpty(),b=editing?!board.undone.isEmpty():!redo.isEmpty();
  backStep.setEnabled(a);nextStep.setEnabled(b);backStep.setAlpha(a?1:.26f);nextStep.setAlpha(b?1:.26f);
 }
 void history(boolean forward){
  if(busy)return;
  if(editing){board.strokeHistory(forward);historyStyle();return;}
  ArrayDeque<File> from=forward?redo:undo;
  if(from.isEmpty())return;
  (forward?undo:redo).push(copy);copy=from.pop();dirty=true;render();
 }
 void historyButtons(LinearLayout t){
  backStep=glyph("undo","撤销",false,()->history(false));nextStep=glyph("redo","重做",false,()->history(true));
  t.addView(backStep);t.addView(nextStep);historyStyle();
 }
 void initBoard(LinearLayout l){
  Board old=board;board=new Board(this);
  if(old!=null&&zoomPage==page){board.zoom=old.zoom;board.offsetX=old.offsetX;board.offsetY=old.offsetY;}
  zoomPage=page;fill(l,board);
 }
 boolean expandedTools;
 void tools(LinearLayout l){
  expandedTools=select;
  footer=dock(l);
  String[] labels={"选择","文字","图片","画笔","图层"};
  String[] ids={"select","text","image","pen","layers"};
  for(int i=0;i<5;i++){
   int k=i;TextView t=glyph(ids[i],labels[i],true,()->{
    if(busy||preview==null)return;
    if(k==0){intake.enabled=false;select=!select;styleSelect();board.invalidate();if(select&&board.hits.isEmpty())msg("未识别出可选内容，可添加文字或图片");}
    if(k==1)input("",s->{if(!s.isEmpty())mark(s,null);});
    if(k==2)startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE),5);
    if(k==3)mark(null,null);
    if(k==4)layers();
   });cell(footer,t);
   if(k==0||k==4)cell(footer,toolHelp(k==0));
  }
  styleSelect();
 }
 View toolHelp(boolean picking){
  String name=picking?"选择":"图层";
  TextView help=new TextView(this){
   final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
   protected void onDraw(Canvas canvas){
    super.onDraw(canvas);
    float x=getWidth()/2f,y=getHeight()/2f;
    pen.setColor(blue());pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(dp(3)/2f);
    canvas.drawCircle(x,y,dp(9),pen);
    pen.setStyle(Paint.Style.FILL);pen.setTextSize(dp(13));pen.setTypeface(Typeface.DEFAULT_BOLD);
    pen.setTextAlign(Paint.Align.CENTER);canvas.drawText("?",x,y-(pen.ascent()+pen.descent())/2,pen);
   }
  };
  help.setMinHeight(dp(52));help.setContentDescription(name+"使用教程");help.setTooltipText(name+"使用教程");
  touch(help,0,24);
  help.setOnClickListener(v->{
   LinearLayout body=box(1);body.setPadding(dp(20),dp(12),dp(20),dp(4));
   TextView flow=label(picking?"选择  →  点原文  →  预览":"图层  →  点一项  →  修改",15);
   flow.setGravity(Gravity.CENTER);flow.setBackground(round(tint(),16));flow.setTextColor(blue());flow.setMinHeight(dp(54));body.addView(flow,-1,-2);
   body.addView(label(picking?"点「选择」，再点页面上可选的文字。修改后先看预览，确认无误再替换。\n\n扫描件或照片里的文字，请用「识别」取词。再次点「选择」可退出。":"点「图层」查看本页用纸页添加的内容。点文字或图片可重新编辑，点手写笔迹可删除整组。\n\n原始 PDF 的内容不会列在这里。",16),-1,-2);
   ScrollView sc=new ScrollView(this);sc.addView(body);
   AlertDialog dialog=new AlertDialog.Builder(this).setTitle(name+"怎么用").setView(sc).setPositiveButton("知道了",null).create();
   dialog.setCanceledOnTouchOutside(true);dialog.show();
  });
  return help;
 }
 void styleSelect(){
  TextView first=(TextView)footer.getChildAt(0);first.setSelected(select);color(first,select?blue():ink());touch(first,select?tint():0,25);
 }
 void pickHit(Board.Hit hit){
  if(busy)return;if(hit.layer)remake(copy,page,hit.id,hit.value,hit.meta);
  else input(hit.value,s->{if(!s.equals(hit.value))safeReplacement(hit,s);});
 }
 void safeReplacement(Board.Hit hit,String replacement){
  if(busy)return;
  final File source=copy;final int token=version,pg=page;busy=true;
  work.execute(()->{
   File candidate=new File(getCacheDir(),"candidate-"+UUID.randomUUID()+".pdf");
   try{
    PaperPdfEdit.preview(source,pg,hit,replacement,candidate);
    runOnUiThread(()->{
     if(version!=token){candidate.delete();return;}
     busy=false;new AlertDialog.Builder(this).setTitle("预览通过：确认替换").setMessage(hit.value+" → "+replacement)
      .setNegativeButton("取消",(d,i)->candidate.delete()).setOnCancelListener(d->candidate.delete())
      .setPositiveButton("确认",(d,i)->{if(version!=token){candidate.delete();return;}stopShare();temps.add(candidate);undo.push(source);redo.clear();copy=candidate;dirty=true;render();}).show();
    });
   }catch(Exception e){candidate.delete();runOnUiThread(()->{if(version==token){busy=false;new AlertDialog.Builder(this).setTitle("原版替换未通过").setMessage("字体或排版可能影响邻近内容，原件未改变。").setNegativeButton("取消",null).setPositiveButton("另建可重排副本",(d,i)->reflowCopy()).show();}});}
  });
 }
 void render(){
  preview=null;editing=false;hidden=false;busy=false;intake.pageChanged();
  LinearLayout l=screen(true);int token=version,index=page;File f=copy;
  header=box(0);header.setPadding(dp(2),0,dp(2),0);l.addView(header);
  header.addView(glyph("back","返回工作区",false,this::leave));
  LinearLayout names=box(1);TextView n=label(title,16);n.setTypeface(Typeface.DEFAULT_BOLD);truncate(n);n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);n.setPadding(0,0,0,0);names.addView(n);
  TextView state=label(dirty?"未保存":"PDF",12);state.setPadding(0,0,0,0);state.setTextColor(gray());if(dirty)names.addView(state);cell(header,names);
  initBoard(l);l.removeView(board);
  historyButtons(header);if(undo.isEmpty()&&redo.isEmpty()){backStep.setVisibility(View.GONE);nextStep.setVisibility(View.GONE);}TextView save=glyph("save","另存 PDF",false,()->{if(!busy)export();});color(save,blue());if(dirty)header.addView(save);
  header.addView(glyph("more","更多",false,()->popup("文档",new String[]{"修改原文片段","跳至页码","适合窗口","另存 PDF","识别并筛选","待校对选区","知识库","编辑 Markdown / 另建可重排副本","授权 AI 当前文档","待确认 PDF","批量识别（暂停/继续）","设置选区方式","模型 API 筛选"},i->{
   if(busy)return;
   if(i==0)lines();if(i==1)jump();if(i==2){board.scaleAt(0,0,1);board.offsetX=board.offsetY=0;}if(i==3)export();if(i==4)intake.toggle();if(i==5)intake.review();if(i==6)knowledge();if(i==7)reflowCopy();if(i==8)shareDocument();if(i==9)pendingLibrary();if(i==10)intake.batch();if(i==11)intake.selectionOptions();if(i==12)PaperModelAi.show(this);
  })));
  readerRow=box(0);fill(l,readerRow);readerRow.addView(board,new LinearLayout.LayoutParams(0,-1,1));
  pageText=new PageText(this);readerRow.addView(pageText);
  tabletReviewPane=box(1);tabletReviewPane.setBackground(round(sheet(),18));tabletReviewPane.setPadding(dp(12),dp(8),dp(12),dp(8));tabletReviewPane.setContentDescription("原件与选区校对并排面板");readerRow.addView(tabletReviewPane,new LinearLayout.LayoutParams(dp(340),-1));setTabletReviewVisible();if(tabletReviewOpen&&tabletReviewAvailable())intake.populateTabletReview();
  LinearLayout nav=box(0);pageBar=nav;nav.setGravity(Gravity.CENTER);l.addView(nav,-1,-2);
  TextView prev=glyph("back","上一页",false,()->turn(-1)),next=glyph("next","下一页",false,()->turn(1));
  prev.setEnabled(page>0);next.setEnabled(page+1<count);prev.setAlpha(page>0?1:.23f);next.setAlpha(page+1<count?1:.23f);
  nav.addView(prev);TextView pages=action((page+1)+" / "+count,this::jump);pages.setTextColor(ink());pages.setTextSize(15);truncate(pages);nav.addView(pages);nav.addView(next);
  gap(nav,14);shareButton=action(documentGrant&&mcp!=null?"共享中":"MCP",this::share);shareButton.setTextSize(14);touch(shareButton,sheet(),24);nav.addView(shareButton);
  selectionPreview=label("",14);selectionPreview.setTextColor(blue());truncate(selectionPreview);selectionPreview.setVisibility(View.GONE);
  selectionPreview.setGravity(Gravity.CENTER_VERTICAL);selectionPreview.setMaxWidth(dp(280));selectionPreview.setPadding(0,0,dp(8),0);
  nav.addView(selectionPreview,new LinearLayout.LayoutParams(0,dp(48),1));
  tools(l);
  LinearLayout recognitionBar=box(0);recognitionRow=recognitionBar;narrow(l,recognitionBar,520,8);intake.bar();
  work.execute(()->{
   try(PdfRenderer pdf=reader(f);PdfRenderer.Page p=pdf.openPage(index)){
    float s=2400f/Math.max(p.getWidth(),p.getHeight());
    Bitmap b=Bitmap.createBitmap(Math.max(1,Math.round(p.getWidth()*s)),Math.max(1,Math.round(p.getHeight()*s)),Bitmap.Config.ARGB_8888);
    b.eraseColor(Color.WHITE);p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
    runOnUiThread(()->{if(token==version){preview=b;board.setPage(b);intake.loadInk();if(intake.enabled)intake.load();if(intake.pendingHighlight!=null&&intake.pendingPage==index){try{intake.setAnchorHighlight(new org.json.JSONObject(intake.pendingHighlight));intake.pendingHighlight=null;board.invalidate();}catch(Exception ignored){}}}else b.recycle();});
    List<Board.Hit> targets=Board.index(f,index,b.getWidth(),b.getHeight());
    runOnUiThread(()->{if(token==version){board.hits=targets;board.invalidate();}});
   }catch(Exception|OutOfMemoryError e){runOnUiThread(()->msg("此页渲染失败"));}
  });
 }
 void retype(){
  Board b=board;input(b.text,s->{if(board==b&&!s.isEmpty()){b.text=s;b.invalidate();}});
 }
 void input(String value,java.util.function.Consumer<String> fn){
  Dialog dialog=new Dialog(this);dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
  LinearLayout l=box(1);l.setBackground(round(sheet(),24));l.setPadding(dp(12),dp(8),dp(12),dp(20));
  EditText field=new EditText(this);field.setHint("输入文字");field.setTextColor(ink());field.setHintTextColor(gray());field.setText(value);field.setSingleLine();field.setImeOptions(6);field.setTextSize(18);
  field.setSelectAllOnFocus(true);field.setBackground(round(bg(),13));field.setPadding(dp(14),dp(12),dp(14),dp(12));
  LinearLayout row=box(0);row.addView(action("取消",dialog::dismiss));TextView t=label(value.isEmpty()?"添加文字":"修改文字",16);t.setTypeface(Typeface.DEFAULT_BOLD);t.setGravity(Gravity.CENTER);cell(row,t);
  Runnable done=()->{dialog.dismiss();fn.accept(field.getText().toString());};
  row.addView(action("完成",done));l.addView(row,-1,-2);gap(l,8);l.addView(field,-1,-2);
  field.setOnEditorActionListener((v,i,e)->{done.run();return true;});dialog.setContentView(l);
  Window w=dialog.getWindow();w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));w.setGravity(Gravity.BOTTOM);w.setDimAmount(.18f);
  w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  field.requestFocus();dialog.show();w.setLayout(Math.min(dp(560),getResources().getDisplayMetrics().widthPixels-dp(16)),-2);
 }
 void jump(){
  EditText e=new EditText(this);e.setInputType(2);
  new AlertDialog.Builder(this).setTitle("跳转到页码").setView(e).setPositiveButton("跳转",(d,i)->{
   try{int p=Integer.parseInt(e.getText().toString());if(p>0&&p<=count){page=p-1;render();}else msg("页码超出范围");}catch(Exception ex){msg("请输入页码");}
  }).show();
 }
 boolean dirty,editing;
 final ArrayDeque<File> undo=new ArrayDeque<>();
 final ArrayList<File> temps=new ArrayList<>();
 Bitmap preview;
 void leave(){if(busy)return;
  if(editing){editing=false;render();return;}
  if(!dirty){home();return;}
  new AlertDialog.Builder(this).setTitle("有未导出的修改").setPositiveButton("另存 PDF",(d,i)->export())
    .setNegativeButton("放弃修改",(d,i)->{dirty=false;home();}).setNeutralButton("继续编辑",null).show();
 }
 void export(){
  if(intake.available()&&!intake.original.equals(copy))msg("编辑副本另存；原件矢量笔迹仍单独保留");
  startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
    .setType("application/pdf").putExtra(Intent.EXTRA_TITLE,title.replaceFirst("(?i)\\.pdf$","")+"-编辑.pdf"),4);
 }
 void save(Uri uri){
  if(uri.equals(current)){msg("请选择新的文件名");return;}
  File f=copy;final String sourceVersion=intake.available()&&intake.original.equals(f)?intake.versionId:null;
  work.execute(()->{
   File snapshot=f;
   try{
    if(sourceVersion!=null)snapshot=PaperAnnotationExport.snapshot(this,intake.store,sourceVersion,f);
    try(InputStream in=new FileInputStream(snapshot);OutputStream out=cr.openOutputStream(uri,"wt")){
     byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
    }
    runOnUiThread(()->{if(copy==f){dirty=false;render();}msg("已另存为 PDF");});
   }catch(Exception|OutOfMemoryError ex){runOnUiThread(()->msg("另存失败，请选择其他位置"));}finally{if(!snapshot.equals(f))snapshot.delete();}
  });
 }
 interface Edit{void apply(File src,int p,File dest)throws Exception;}
 void change(Edit job){if(busy)return;busy=true;intake.enabled=false;intake.inkActive=false;intake.ink=null;intake.highlight.clear();stopShare();
  File old=copy;int p=page;int token=++version;msg("正在应用修改…");
  work.execute(()->{
   try{
    File next=File.createTempFile("edit",".pdf",getCacheDir());temps.add(next);
    job.apply(old,p,next);
    try(PdfRenderer pdf=reader(next);PdfRenderer.Page check=pdf.openPage(p)){
     if(check.getWidth()<1)throw new IOException();
    }
    runOnUiThread(()->{if(token==version){redo.clear();undo.push(old);copy=next;dirty=true;editing=false;render();}});
   }catch(Exception|OutOfMemoryError e){runOnUiThread(()->{busy=false;msg("修改失败，可能缺少字形或文件受限。原件未变。");});}
  });
 }
 volatile Mcp mcp; boolean documentGrant;
 Relay relay;
 TextView shareButton,selectionPreview;
 void stopShare(){
  if(libraryActive&&mcp!=null)mcp.close();libraryActive=false;libraryWrite=false;
  documentGrant=false;  if(relay!=null){relay.close();relay=null;}
  if(mcp!=null){mcp.close();mcp=null;}
  if(shareButton!=null)shareButton.setText("MCP");
 }
 void share(){
  if(preview==null){msg("页面正在加载");return;}
  if(busy)return;if(mcp!=null){showAccess(mcp);return;}
  new AlertDialog.Builder(this).setTitle("共享当前第 "+(page+1)+" 页")
   .setMessage("允许已授权的客户端读取本页文字、图层与预览图。修改需逐次确认。翻页、应用修改或退出文档即断开。远程模式下网关可看到共享内容。")
   .setPositiveButton("仅本机",(d,i)->connect("",""))
   .setNeutralButton("远程网关",(d,i)->remote())
   .setNegativeButton("取消",null).show();
 }
 void remote(){remote(false);}
 void remote(boolean document){remote(document,null,false,null);}
 void remote(boolean document,File library,boolean write,String scope){
  LinearLayout l=box(1);EditText url=new EditText(this),key=new EditText(this);
  url.setHint("https://你的网关域名");url.setSingleLine();url.setText(prefs.getString("gateway",""));
  key.setHint("设备连接密钥");key.setSingleLine();key.setInputType(129);l.addView(url);l.addView(key);
  new AlertDialog.Builder(this).setTitle("连接私有 HTTPS 网关").setView(l)
   .setMessage("仅使用自己信任的 Paper 网关。密钥不保存在手机上。")
   .setPositiveButton("连接",(d,i)->{String base=url.getText().toString().trim();if(!base.isEmpty()){if(library==null)connect(base,key.getText().toString().trim(),document);else startLibrary(library,write,base,key.getText().toString().trim(),scope);}})
   .setNegativeButton("取消",null).show();
 }
 void showAccess(Mcp m){
  if(m!=mcp)return;
  String endpoint=relay==null?Mcp.URL:relay.base+"/mcp";
  AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(libraryActive?(libraryWrite?"知识库 · 可修改":"知识库 · 只读"):documentGrant?"已授权当前文档":"已共享第 "+(page+1)+" 页")
   .setMessage(endpoint+(relay==null?"\n\n使用 Bearer 令牌，仅限同设备客户端。":"\n\n请在客户端使用网关的独立访问令牌。"))
   .setPositiveButton("关闭窗口",null).setNegativeButton("停止共享",(d,i)->stopShare());
  if(relay==null)b.setNeutralButton("复制令牌",(d,i)->{
   android.content.ClipData clip=ClipData.newPlainText("Paper MCP",m.token);
   android.os.PersistableBundle flags=new android.os.PersistableBundle();flags.putBoolean("android.content.extra.IS_SENSITIVE",true);clip.getDescription().setExtras(flags);
   getSystemService(ClipboardManager.class).setPrimaryClip(clip);msg("令牌已复制，请勿公开");
  });else b.setNeutralButton("复制 MCP 地址",(d,i)->{getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Paper MCP",endpoint));msg("已复制地址，另需网关访问令牌");});b.show();
 }
 void shareDocument(){
  if(!intake.available()||!intake.original.equals(copy)||dirty){msg("请先回到已保留的原件");return;}
  new AlertDialog.Builder(this).setTitle("授权 AI 当前文档").setMessage("授权范围仅当前原件版本，允许读取其识别与摘录；写入和附件/导出每次需确认。不会共享其他文档。")
   .setPositiveButton("本机",(d,i)->connect("","",true)).setNeutralButton("远程网关",(d,i)->remote(true)).setNegativeButton("取消",null).show();
 }
 void connect(String url,String key){connect(url,key,false);}
 void connect(String url,String key,boolean document){
  stopShare();File source=copy;int pg=page;int token=version;Bitmap image=preview;
  final WorkspaceMcp workspace;
  try{if(document){PaperAgentHost host=new PaperAgentHost(this,intake.workspaceId,intake.versionId);workspace=new WorkspaceMcp(new PaperWorkspaceBackend(intake.store,intake.workspaceId,intake.versionId,host),intake.workspaceId,intake.versionId,true);}else workspace=null;}catch(Exception e){msg("无法授权当前文档");return;}
  class Target implements Mcp.WorkspaceTarget{
   public WorkspaceMcp workspace(){return workspace;}
   Mcp owner;
   volatile String state="ready";
   public String list()throws Exception{
    if(owner!=mcp)throw new IOException();
    return Mcp.obj("page",pg+1,"runs",new org.json.JSONArray(Engine.text(source,pg,-1,null,null)),"layers",Engine.layers(source,pg)).toString();
   }
   public Bitmap preview()throws Exception{
    if(owner!=mcp)throw new IOException();
    float s=Math.min(1f,1400f/Math.max(image.getWidth(),image.getHeight()));
    return Bitmap.createScaledBitmap(image,Math.max(1,(int)(s*image.getWidth())),Math.max(1,(int)(s*image.getHeight())),true);
   }
   public String status(){return state;}
   public synchronized String propose(String n,org.json.JSONObject a)throws Exception{
    if(owner!=mcp||"pending".equals(state))throw new IOException();
    int id=a.optInt("id",-1);String txt=a.optString("text","");
    String desc;Bitmap pic=null;File replacementCandidate=null;boolean remove=n.equals("delete_layer"),edit=n.equals("edit_layer"),replace=n.equals("replace_text");
    if(replace){
     String before=Engine.text(source,pg,-1,null,null).get(id);Board.Hit hit=null;
     for(Board.Hit item:Board.indexRuns(source,pg,image.getWidth(),image.getHeight()))if(!item.layer&&item.id==id){hit=item;break;}
     if(hit==null)throw new IOException("未能精确定位原文字段");
     replacementCandidate=new File(getCacheDir(),"mcp-preview-"+UUID.randomUUID()+".pdf");
     PaperPdfEdit.preview(source,pg,id,before,txt,hit.r,replacementCandidate);
     desc="原文  "+before+"\n改为  "+txt+"\n预览未发现选区外变化。";
    }
    else if(remove||edit){
     org.json.JSONObject item=Engine.layers(source,pg).getJSONObject(id);
     desc=(remove?"删除":"调整")+"图层 "+(id+1)+"  "+item.optString("text",item.optString("kind"));
     if(edit){
      if("image".equals(item.optString("kind")))pic=Engine.picture(source,pg,id);
      else if(item.has("text"))desc+="\n改为  "+txt;else throw new IOException();
     }
    }else if(n.equals("add_image")){
     byte[] bytes=android.util.Base64.decode(a.getString("base64"),0);
     BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
     BitmapFactory.decodeByteArray(bytes,0,bytes.length,opts);
     if(opts.outWidth<1||opts.outHeight<1||(long)opts.outWidth*opts.outHeight>6000000)throw new IOException();
     pic=BitmapFactory.decodeByteArray(bytes,0,bytes.length);if(pic==null)throw new IOException();desc="插入图片";
    }else desc="新增文字  "+txt;
    Bitmap photo=pic;String summary=desc;final File acceptedCandidate=replacementCandidate;if(acceptedCandidate!=null)temps.add(acceptedCandidate);
    state="pending";
    runOnUiThread(()->{
     if(token!=version||owner!=mcp)return;
     AlertDialog.Builder dialog=new AlertDialog.Builder(Home.this).setTitle("MCP 修改建议 · 第 "+(pg+1)+" 页").setMessage(summary);
     if(photo!=null){ImageView sample=new ImageView(Home.this);sample.setAdjustViewBounds(true);sample.setMaxHeight(dp(180));sample.setImageBitmap(photo);dialog.setView(sample);}
     dialog.setOnCancelListener(d->{state="rejected";if(acceptedCandidate!=null)acceptedCandidate.delete();}).setNegativeButton("拒绝",(d,i)->{state="rejected";if(acceptedCandidate!=null)acceptedCandidate.delete();})
      .setPositiveButton(remove||replace?"应用":"调整位置",(d,i)->{
       if(token!=version||owner!=mcp){msg("授权已过期");return;}
       stopShare();
       if(remove)change((s,p,out)->Engine.remove(s,p,id,out));
       else if(replace)change((s,p,out)->{if(acceptedCandidate==null||!acceptedCandidate.exists())throw new IOException();try(InputStream in=new FileInputStream(acceptedCandidate);OutputStream dest=new FileOutputStream(out)){byte[] buf=new byte[8192];int nn;while((nn=in.read(buf))!=-1)dest.write(buf,0,nn);}finally{acceptedCandidate.delete();}});
       else if(edit)remake(source,pg,id,photo==null?txt:null,a);
       else mark(photo==null?txt:null,photo,source,a);
      }).show();
    });
    return "pending: confirm on phone. Approval ends this page session.";
   }
  }
  Target t=new Target();Mcp m=new Mcp(t);t.owner=m;mcp=m;documentGrant=document;shareButton.setText("连接中");
  Runnable ready=()->runOnUiThread(()->{if(mcp==m){shareButton.setText("共享中");showAccess(m);}});
  Runnable error=()->runOnUiThread(()->{if(mcp==m){stopShare();msg("连接失败，请检查地址、密钥或端口");}});
  if(url.isEmpty())m.start(ready,error);
  else try{relay=new Relay(url,key,m);prefs.edit().putString("gateway",url).apply();relay.start(ready,error);}catch(Exception e){error.run();}
  new Handler(Looper.getMainLooper()).postDelayed(()->{if(mcp==m){stopShare();msg("共享已自动到期");}},15*60*1000);
 }
 void layers(){
  int token=version,p=page;File f=copy;
  work.execute(()->{
   try{
    org.json.JSONArray arr=Engine.layers(f,p);String[] names=new String[arr.length()];
    for(int i=0;i<names.length;i++){
     org.json.JSONObject o=arr.getJSONObject(i);
     names[i]=(i+1)+"  "+(o.has("text")?o.getString("text"):o.optString("kind").equals("ink")?"手写笔迹":"图片");
    }
    runOnUiThread(()->{
     if(version!=token)return;
     if(names.length==0){msg("本页还没有纸页图层");return;}
     popup("本页图层",names,id->{
      org.json.JSONObject o=arr.optJSONObject(id);
      boolean ink="ink".equals(o.optString("kind"));
      if(ink)popup("手写笔迹",new String[]{"删除本组笔迹"},k->change((src,n,out)->Engine.remove(src,n,id,out)));
      else remake(f,p,id,o.has("text")?o.optString("text"):null,o);
     });
    });
   }catch(Exception e){runOnUiThread(()->msg("无法读取图层"));} 
  });
 }
 void remake(File f,int p,int id,String value,org.json.JSONObject o){
  int token=version;
  work.execute(()->{
   try{
    File bg=File.createTempFile("paperbg",".pdf",getCacheDir());temps.add(bg);
    Engine.remove(f,p,id,bg);Bitmap picture=value==null?Engine.picture(f,p,id):null;
    try(PdfRenderer pdf=reader(bg);PdfRenderer.Page pg=pdf.openPage(p)){
     float s=2400f/Math.max(pg.getWidth(),pg.getHeight());
     Bitmap b=Bitmap.createBitmap(Math.max(1,Math.round(s*pg.getWidth())),Math.max(1,Math.round(s*pg.getHeight())),Bitmap.Config.ARGB_8888);
     b.eraseColor(Color.WHITE);pg.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
     runOnUiThread(()->{if(token==version){preview=b;mark(value,picture,bg,o);}});
    }
   }catch(Exception|OutOfMemoryError e){runOnUiThread(()->msg("无法编辑该图层"));}
  });
 }
 void lines(){
  int v=version,p=page;File f=copy;
  work.execute(()->{
   try{
    java.util.List<Board.Hit> visual=new java.util.ArrayList<>();
    for(Board.Hit hit:Board.index(f,p,1,1))if(!hit.layer)visual.add(hit);
    String[] a=new String[visual.size()];for(int i=0;i<a.length;i++)a[i]=visual.get(i).value;
    runOnUiThread(()->{
     if(version!=v)return;
     if(a.length==0){new AlertDialog.Builder(this).setTitle("无安全的原版文字定位").setMessage("可新建可重排副本进行连续编辑，原件不会改动。").setNegativeButton("取消",null).setPositiveButton("可重排副本",(d,i)->reflowCopy()).show();return;}
     new AlertDialog.Builder(this).setTitle("选择本页视觉文字行").setItems(a,(d,i)->{if(v==version){Board.Hit selection=visual.get(i);input(selection.value,s->safeReplacement(selection,s));}}).show();
    });
   }catch(Exception|OutOfMemoryError e){runOnUiThread(()->msg("本页不支持直接改字"));}
  });
 }
 void openSourceAnchor(org.json.JSONObject anchor){
  if(dirty){msg("先另存当前修改，再回到原件");return;}
  stopShare();final String vid=anchor.optString("version_id");final int pg=anchor.optInt("page",-1);
  if(vid.isEmpty()||pg<0){msg("来源定位不完整，未跳转");return;}
  final String savedAnchor=anchor.toString();
  final int start=version;
  work.execute(()->{
   try{
    org.json.JSONObject v=intake.store.getVersion(vid);File f=intake.displayFile(v,null);
    int n,rot;try(PdfRenderer pdf=reader(f)){n=pdf.getPageCount();if(pg>=n)throw new IOException();}
    try(com.tom_roush.pdfbox.pdmodel.PDDocument doc=com.tom_roush.pdfbox.pdmodel.PDDocument.load(f)){rot=doc.getPage(pg).getRotation();}
    runOnUiThread(()->{
     if(start!=version)return;
     try{
      intake.clearDocument();intake.bind(v);getSharedPreferences("paper_library",MODE_PRIVATE).edit().putLong("organize:"+intake.workspace()+":"+intake.versionId+":recent",System.currentTimeMillis()).apply();intake.original=f;intake.rotation=rot;intake.pendingHighlight=savedAnchor;intake.pendingPage=pg;
      current=Uri.parse(v.getString("uri"));copy=f;title=v.getString("name");count=n;page=pg;dirty=false;editing=false;select=false;undo.clear();redo.clear();render();
     }catch(Exception e){msg("无法打开该版本原件");}
    });
   }catch(Exception e){runOnUiThread(()->msg("原件不可用或校验失败，未替换成其他同名文件"));}
  });
 }
 void knowledge(){new LibraryPanel(0).show();}
 void pendingLibrary(){new LibraryPanel(1).show();}
 boolean libraryActive,libraryWrite;
 void libraryGrant(File dir){libraryGrant(dir,null);}
 void libraryGrant(File dir,String scope){
  if(scope==null){
   try{TreeSet<String> names=PaperEditor.Document.libraryNames(dir);
    if(names.isEmpty()){msg("请先确认 PDF 并命名知识库");return;}
    String[] options=names.toArray(new String[0]);popup("选择授权的知识库",options,i->libraryGrant(dir,options[i]));
   }catch(Exception e){msg("知识库读取失败");}return;
  }
  if(mcp!=null){showAccess(mcp);return;}
  new AlertDialog.Builder(this).setTitle("授权「"+scope+"」· 15 分钟")
   .setMessage("允许 Agent 读取这个库的讲义和来源位置，含之后确认加入的文档。草稿和回收站不共享。开启修改后可直接改写内容并生成新版本。不会修改原件。退出当前页面可能断开。")
   .setPositiveButton("只读",(d,i)->libraryRoute(dir,false,scope))
   .setNeutralButton("允许修改",(d,i)->libraryRoute(dir,true,scope)).setNegativeButton("取消",null).show();
 }
 void libraryRoute(File dir,boolean write,String scope){
  new AlertDialog.Builder(this).setTitle(write?"读写连接":"只读连接")
    .setMessage("远程连接使用已部署的 Paper 网关，网关可见共享内容。")
    .setPositiveButton("本机",(d,i)->startLibrary(dir,write,"","",scope))
    .setNeutralButton("远程网关",(d,i)->remote(false,dir,write,scope)).setNegativeButton("取消",null).show();
 }
 void startLibrary(File dir,boolean write,String url,String key,String scope){
  if(!dir.equals(composerRoot()))return;
  stopShare();Mcp m=new Mcp(new Mcp.Library(dir,write,getSharedPreferences("paper_library",MODE_PRIVATE),scope));mcp=m;libraryActive=true;libraryWrite=write;
  Runnable ready=()->runOnUiThread(()->{if(mcp==m)showAccess(m);});
  Runnable error=()->runOnUiThread(()->{if(mcp==m){stopShare();msg("连接失败，请检查网关或端口");}});
  if(url.isEmpty())m.start(ready,error);
  else try{relay=new Relay(url,key,m);prefs.edit().putString("gateway",url).apply();relay.start(ready,error);}catch(Exception e){error.run();}
  new Handler(Looper.getMainLooper()).postDelayed(()->{if(mcp==m){stopShare();msg("知识库共享已到期");}},15*60*1000);
 }
 void notesLibrary(){
  try{String ws=intake.workspace();PaperKnowledgeUi.show(this,new PaperKnowledge(intake.store,ws),anchor->openSourceAnchor(anchor),(name,ids)->PaperEditor.openFromStore(this,composerRoot(),intake.store,ws,name,ids,()->{},this::exportComposer,this::showComposerSources));}
  catch(Exception e){msg("知识库打开失败："+e.getClass().getSimpleName());}
 }
 void reflowCopy(){
  if(copy==null||busy)return;
  File file=copy;int index=page, token=version;
  work.execute(()->{
   try{
    String md;
    try(com.tom_roush.pdfbox.pdmodel.PDDocument doc=com.tom_roush.pdfbox.pdmodel.PDDocument.load(file)){md=new com.tom_roush.pdfbox.text.PDFTextStripper().getText(doc);}
    final String text=md;
    runOnUiThread(()->{if(token==version)openComposer(title.replaceFirst("(?i)\\.pdf$","")+"-重排",text);});
   }catch(Exception e){runOnUiThread(()->msg("无法读取文档文字，请使用识别模式或粘贴原文"));}
  });
 }
 File composerRoot(){return composerRoot(intake.workspace());}
 File composerRoot(String workspace){return new File(new File(getFilesDir(),"composer"),workspace);}
 private void openComposer(String name,String md){try{PaperEditor.openDocument(this,PaperEditor.Document.newDraft(composerRoot(),name,md),()->{},this::exportComposer,this::showComposerSources);}catch(Exception ex){msg("创建草稿失败");}}
 void pdfActions(PaperEditor.Document doc){
  popup("已入知识库 · PDF 和 Markdown",new String[]{"导出 PDF","导出 Markdown","编辑全文","同步到文件夹","打开知识库"},i->{
   if(i==2)PaperEditor.openDocument(this,doc,()->{},this::exportComposer,this::showComposerSources);
   else if(i<4)exportComposer(doc,new String[]{"pdf","md","","sync"}[i]);else knowledge();
  });
 }
 private void composerLibrary(){knowledge();}
 void showComposerSources(PaperEditor.Document doc,String blockId){
  try{org.json.JSONArray a=doc.getSources(intake.store,blockId);if(a.length()==0){msg("该行没有来源");return;}String[] labels=new String[a.length()];for(int i=0;i<labels.length;i++){org.json.JSONObject o=a.getJSONObject(i);labels[i]=(o.optJSONObject("version")==null?o.optString("name","原件"):o.optJSONObject("version").optString("name","原件"))+" · 第 "+(o.optInt("page",-1)+1)+" 页";}
   if(a.length()==1&&a.getJSONObject(0).has("version_id")){openSourceAnchor(a.getJSONObject(0));return;}new AlertDialog.Builder(this).setTitle("选择来源").setItems(labels,(d,i)->openSourceAnchor(a.optJSONObject(i))).show();
  }catch(Exception e){msg("来源不可用");}
 }
 void exportComposer(PaperEditor.Document doc,String kind){
  if("sync".equals(kind)||"sync-status".equals(kind)){
   Uri dest=root;String saved=prefs.getString("paper_sync_tree:"+doc.id,"");if(!saved.isEmpty())dest=Uri.parse(saved);
   if(dest==null){if("sync-status".equals(kind)){try{showSyncResult(PaperSync.readStatus(doc));}catch(Exception e){msg("尚未建立同步");}return;}
    pendingSyncDoc=doc;pendingSyncKind=kind;Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(pick,11);return;
   }
   syncComposer(doc,kind,dest);return;
  }
  editorExport=doc;editorKind=kind;String mime="md".equals(kind)?"text/markdown":"bundle".equals(kind)?"application/zip":"application/pdf";
  startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE,"复习讲义."+("bundle".equals(kind)?"zip":kind)),7);
 }
 void syncComposer(PaperEditor.Document doc,String kind,Uri tree){
  boolean inspect="sync-status".equals(kind);
  msg(inspect?"正在验证已发布版本…":"正在同步讲义与附件…");
  work.execute(()->{try{
   org.json.JSONObject state=inspect?PaperSync.inspect(this,tree,doc):PaperSync.sync(this,tree,doc);
   runOnUiThread(()->showSyncResult(state));
  }catch(Exception e){runOnUiThread(()->msg("同步失败，旧版本保留，可重新授权后重试"));}
  });
 }
 void showSyncResult(org.json.JSONObject state){
  String status=state.optString("state","not_synced"),message=state.optString("message","");
  String label="complete".equals(status)?"完成":("conflict".equals(status)?"存在冲突，双方版本已保留":("pending".equals(status)?"尚未完成":("failed".equals(status)?"失败，旧版本保留":"未同步")));
  new AlertDialog.Builder(this).setTitle("同步状态："+label).setMessage("本机版本 "+state.optLong("local_revision",-1)+"\n已发布版本 "+state.optLong("published_revision",-1)+"\n"+message).setPositiveButton("关闭",null).show();
 }
 PaperEditor.Document pendingSyncDoc;String pendingSyncKind;
 PaperEditor.Document editorExport;String editorKind="pdf";
 void photo(Uri u){
  int v=version;
  work.execute(()->{
   try{
    Bitmap b=ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr,u),(decoder,info,s)->{
     decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
     decoder.setTargetSampleSize(Math.max(1,Math.max(info.getSize().getWidth(),info.getSize().getHeight())/1200));
    });
    runOnUiThread(()->{if(v==version&&preview!=null)mark(null,b);});
   }catch(Exception|OutOfMemoryError e){runOnUiThread(()->msg("图片读取失败"));}
  });
 }
 void mark(String text,Bitmap photo){mark(text,photo,copy,new org.json.JSONObject());}
 void mark(String text,Bitmap photo,File base,org.json.JSONObject meta){
  intake.enabled=false;intake.inkActive=false;intake.highlight.clear();editing=true;hidden=false;background=base;LinearLayout l=screen();LinearLayout top=box(0);l.addView(top);
  initBoard(l);Board b=board;b.paper=preview;b.pen=text==null&&photo==null;b.text=text;b.photo=photo;
  b.x=(float)meta.optDouble("x",.12);b.y=(float)meta.optDouble("y",.32);b.size=(float)meta.optDouble("size",1);b.color=meta.optInt("color",b.pen?0xffde3830:0xff171a20);
  top.addView(action("取消",this::leave));
  TextView name=label(b.pen?"画笔":text!=null?"文字":"图片",17);name.setTypeface(Typeface.DEFAULT_BOLD);name.setGravity(Gravity.CENTER);truncate(name);cell(top,name);
  if(b.pen)historyButtons(top);
  TextView done=action("完成",()->{if(!busy)b.finish();});primary(done);top.addView(done);
  TextView hint=label(b.pen?"单指书写，双指缩放":"拖动选框移动，拖右下角缩放",13);hint.setGravity(Gravity.CENTER);hint.setTextColor(gray());l.addView(hint,-1,-2);
  LinearLayout controls=dock(l);
  if(!b.pen){
   if(text!=null)cell(controls,glyph("text","改字",true,this::retype));
   cell(controls,glyph("minus","缩小",true,()->{b.size=Math.max(.2f,b.size*.85f);b.invalidate();}));
   cell(controls,glyph("plus","放大",true,()->{b.size=Math.min(3,b.size*1.15f);b.invalidate();}));
   if(text!=null)cell(controls,glyph("pen","颜色",true,()->popup("文字颜色",new String[]{"黑色","蓝色","红色","绿色","白色"},i->{b.color=new int[]{0xff171a20,0xff005ed0,0xffda3026,0xff007c58,Color.WHITE}[i];b.invalidate();})));
   if(base!=copy){
    TextView del=glyph("delete","删除",true,()->change((f,i,out)->{try(FileInputStream in=new FileInputStream(base);FileOutputStream dest=new FileOutputStream(out)){byte[] buf=new byte[8192];int n;while((n=in.read(buf))>0)dest.write(buf,0,n);}}));
    color(del,red());cell(controls,del);
   }
  }else{
   int[] palette={0xff171a20,0xff005ed0,0xffde3830,0xff007c58,0x89ffcd00};
   for(int i=0;i<palette.length;i++){
    int c=palette[i];TextView swatch=action("●",()->{
     b.color=c;for(int j=0;j<controls.getChildCount();j++){View child=controls.getChildAt(j);child.setSelected(palette[j]==c);touch(child,palette[j]==c?tint():0,25);}
    });
    swatch.setTextSize(23);swatch.setPadding(0,0,0,0);swatch.setContentDescription(new String[]{"黑笔","蓝笔","红笔","绿笔","荧光笔"}[i]);swatch.setTextColor(c|0xff000000);
    swatch.setSelected(c==b.color);touch(swatch,c==b.color?tint():0,25);cell(controls,swatch);
   }
  }
 }
 public void onBackPressed(){if(intake!=null&&intake.enabled){if(intake.hasSelection())intake.cancelSelection();else intake.toggle();return;}if(hidden&&board!=null)toggleBars();else if(select&&!editing&&current!=null&&preview!=null){select=false;styleSelect();board.invalidate();}else if(current!=null)leave();else super.onBackPressed();}
 protected void onDestroy(){if(intake!=null)intake.hideBubble();stopShare();version++;work.execute(()->{for(File f:temps)f.delete();new File(getCacheDir(),session+".pdf").delete();});work.shutdown();super.onDestroy();}
}

