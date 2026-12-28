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
 LinearLayout list;
 String title;
 File copy; final String session=UUID.randomUUID().toString();

 LinearLayout screen(){stopShare();
  version++;LinearLayout l=box(1);l.setBackgroundColor(bg());l.setPadding(0,dp(4),0,dp(6));setContentView(l);return l;
 }
 void msg(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
 public void onCreate(Bundle b){
  super.onCreate(b);requestWindowFeature(Window.FEATURE_NO_TITLE);com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(getApplicationContext());prefs=getSharedPreferences("paper",0);cr=getContentResolver();
  getWindow().setStatusBarColor(bg());getWindow().setNavigationBarColor(bg());getWindow().getDecorView().setSystemUiVisibility(dark()?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);home();
 }
 String name(Uri u){
  try(Cursor c=cr.query(u,new String[]{"_display_name"},null,null,null)){
   if(c!=null&&c.moveToFirst()&&c.getString(0)!=null)return c.getString(0);
  }catch(Exception ignored){}return "文档";
 }
 void welcome(LinearLayout panel){
  TextView folder=label("选择工作区",20);folder.setGravity(Gravity.CENTER);panel.addView(folder,-1,-2);
  TextView sub=label("选择本机或云盘文件夹，\n下次打开时从这里继续。",15);sub.setGravity(Gravity.CENTER);sub.setTextColor(gray());panel.addView(sub,-1,-2);gap(panel,14);
  TextView pick=action("选择文件夹",()->pick(1));primary(pick);panel.addView(pick,-1,-2);
 }
 void home(){
  current=null;hidden=false;preview=null;board=null;undo.clear();redo.clear();dirty=false;select=false;zoomPage=-1;
  String key=prefs.getString("root","");root=key.isEmpty()?null:Uri.parse(key);
  LinearLayout l=screen();int token=version;
  LinearLayout top=box(0);TextView head=label(root==null?"纸页":prefs.getString("name"+root,"工作区"),31);truncate(head);cell(top,head);
  TextView choose=glyph("folder","切换工作区",false,this::spaces);color(choose,blue());touch(choose,sheet(),24);top.addView(choose);narrow(l,top,720,12);
  ScrollView sc=new ScrollView(this);sc.setFillViewport(true);LinearLayout content=box(1);content.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);sc.addView(content);list=box(1);list.setGravity(Gravity.TOP);narrow(content,list,720,18);fill(l,sc);
  LinearLayout bar=dock(l);TextView open=action("打开 PDF",()->pick(2));cell(bar,open);
  TextView add=action("＋ 新建",this::create);primary(add);cell(bar,add);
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
      if(n!=null&&("application/pdf".equals(c.getString(2))||n.toLowerCase(Locale.ROOT).endsWith(".pdf")))
       rows.add(new Entry(DocumentsContract.buildDocumentUriUsingTree(tree,c.getString(0)),n,c.getLong(3)));
     }
    }
    rows.sort((a,b)->Long.compare(b.time,a.time));
    runOnUiThread(()->{
     if(token!=version)return;head.setText(title);prefs.edit().putString("name"+tree,title).apply();
     TextView sub=label(rows.size()+" 份 PDF · 最近修改",14);sub.setTextColor(gray());list.removeAllViews();list.addView(sub);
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
  names.add("＋ 选择其他文件夹");
  popup("工作区",names.toArray(new String[0]),i->{
   if(i==ids.size())pick(1);else{prefs.edit().putString("root",ids.get(i)).apply();home();}
  });
 }
 void pick(int code){
  Intent i=new Intent(code==1?Intent.ACTION_OPEN_DOCUMENT_TREE:code==2?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT);
  if(code!=1)i.addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf");
  if(code==3)i.putExtra(Intent.EXTRA_TITLE,"笔记.pdf");
  i.addFlags(67);try{startActivityForResult(i,code);}catch(Exception ex){msg("未找到系统文件选择器");}
 }
 protected void onActivityResult(int code,int result,Intent data){
  super.onActivityResult(code,result,data);
  if(result!=RESULT_OK||data==null||data.getData()==null)return;
  Uri u=data.getData();if(code==4){save(u);return;}if(code==5){photo(u);return;}
  if(code==1){
   try{cr.takePersistableUriPermission(u,data.getFlags()&3);}catch(Exception e){msg("此位置不能长期授权，请单独打开 PDF");return;}
   Set<String> ids=new HashSet<>(prefs.getStringSet("trees",Collections.emptySet()));ids.add(u.toString());
   prefs.edit().putStringSet("trees",ids).putString("root",u.toString()).apply();home();
  }else if(code==2)open(u);else if(code==3)blank(u,null);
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
  current=u;LinearLayout l=screen();int token=version;l.addView(action("‹ 工作区",this::home));l.addView(label("正在打开 PDF…",18));
  work.execute(()->{
   try{
    File f=new File(getCacheDir(),session+".pdf");
    try(InputStream in=cr.openInputStream(u);OutputStream out=new FileOutputStream(f)){
     byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
    }
    String n=name(u);
    try(PdfRenderer pdf=reader(f)){
     int pages=pdf.getPageCount();if(pages<1)throw new IOException();
     runOnUiThread(()->{
      if(version!=token)return;
      copy=f;title=n;count=pages;page=Math.min(count-1,prefs.getInt("pos"+u,0));render();
     });
    }
   }catch(Exception e){runOnUiThread(()->{if(token==version){home();msg("无法读取，请检查文件、网络或 PDF 密码");}});}
  });
 }
 PdfRenderer reader(File f)throws IOException{return new PdfRenderer(ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY));}
 Board board;
 TextView backStep,nextStep;
 File background;
 boolean select,busy,hidden;
 final ArrayDeque<File> redo=new ArrayDeque<>();
 LinearLayout header,footer;
 View pageBar;
 int zoomPage=-1;
 void toggleBars(){
  hidden=!hidden;int v=hidden?View.GONE:View.VISIBLE;
  header.setVisibility(v);footer.setVisibility(v);pageBar.setVisibility(v);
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
 void tools(LinearLayout l){
  footer=dock(l);
  String[] labels={"选择","文字","图片","画笔","图层"};
  String[] ids={"select","text","image","pen","layers"};
  for(int i=0;i<5;i++){
   int k=i;TextView t=glyph(ids[i],labels[i],true,()->{
    if(busy||preview==null)return;
    if(k==0){select=!select;styleSelect();board.invalidate();if(select&&board.hits.isEmpty())msg("未识别出可选内容，可添加文字或图片");}
    if(k==1)input("",s->{if(!s.isEmpty())mark(s,null);});
    if(k==2)startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE),5);
    if(k==3)mark(null,null);
    if(k==4)layers();
   });cell(footer,t);
  }
  styleSelect();
 }
 void styleSelect(){
  TextView first=(TextView)footer.getChildAt(0);first.setSelected(select);color(first,select?blue():ink());touch(first,select?tint():0,25);
 }
 void pickHit(Board.Hit hit){
  if(busy)return;if(hit.layer)remake(copy,page,hit.id,hit.value,hit.meta);
  else input(hit.value,s->{if(!s.equals(hit.value))change((src,n,out)->Engine.text(src,n,hit.id,s,out));});
 }
 void render(){
  preview=null;editing=false;hidden=false;busy=false;
  LinearLayout l=screen();int token=version,index=page;File f=copy;
  header=box(0);header.setPadding(dp(2),0,dp(2),0);l.addView(header);
  header.addView(glyph("back","返回工作区",false,this::leave));
  LinearLayout names=box(1);TextView n=label(title,16);n.setTypeface(Typeface.DEFAULT_BOLD);truncate(n);n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);n.setPadding(0,0,0,0);names.addView(n);
  TextView state=label(dirty?"未保存":"PDF",12);state.setPadding(0,0,0,0);state.setTextColor(gray());names.addView(state);cell(header,names);
  initBoard(l);l.removeView(board);
  historyButtons(header);TextView save=glyph("save","另存 PDF",false,()->{if(!busy)export();});color(save,blue());header.addView(save);
  header.addView(glyph("more","更多",false,()->popup("文档",new String[]{"修改原文片段","跳至页码","适合窗口","另存 PDF"},i->{
   if(busy)return;
   if(i==0)lines();if(i==1)jump();if(i==2){board.scaleAt(0,0,1);board.offsetX=board.offsetY=0;}if(i==3)export();
  })));
  fill(l,board);
  LinearLayout nav=box(0);pageBar=nav;nav.setGravity(Gravity.CENTER);l.addView(nav,-1,-2);
  TextView prev=glyph("back","上一页",false,()->turn(-1)),next=glyph("next","下一页",false,()->turn(1));
  prev.setEnabled(page>0);next.setEnabled(page+1<count);prev.setAlpha(page>0?1:.23f);next.setAlpha(page+1<count?1:.23f);
  nav.addView(prev);TextView pages=action((page+1)+" / "+count,this::jump);pages.setTextColor(ink());pages.setTextSize(15);truncate(pages);nav.addView(pages);nav.addView(next);
  gap(nav,14);shareButton=action("MCP",this::share);shareButton.setTextSize(14);touch(shareButton,sheet(),24);nav.addView(shareButton);
  tools(l);
  work.execute(()->{
   try(PdfRenderer pdf=reader(f);PdfRenderer.Page p=pdf.openPage(index)){
    float s=2400f/Math.max(p.getWidth(),p.getHeight());
    Bitmap b=Bitmap.createBitmap(Math.max(1,Math.round(p.getWidth()*s)),Math.max(1,Math.round(p.getHeight()*s)),Bitmap.Config.ARGB_8888);
    b.eraseColor(Color.WHITE);p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
    runOnUiThread(()->{if(token==version){preview=b;board.setPage(b);}else b.recycle();});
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
  startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
    .setType("application/pdf").putExtra(Intent.EXTRA_TITLE,title.replaceFirst("(?i)\\.pdf$","")+"-编辑.pdf"),4);
 }
 void save(Uri uri){
  if(uri.equals(current)){msg("请选择新的文件名");return;}
  File f=copy;
  work.execute(()->{
   try{
    try(InputStream in=new FileInputStream(f);OutputStream out=cr.openOutputStream(uri,"wt")){
     byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
    }
    runOnUiThread(()->{if(copy==f){dirty=false;render();}msg("已另存为 PDF");});
   }catch(Exception ex){runOnUiThread(()->msg("另存失败，请选择其他位置"));}
  });
 }
 interface Edit{void apply(File src,int p,File dest)throws Exception;}
 void change(Edit job){if(busy)return;busy=true;stopShare();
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
 volatile Mcp mcp;
 Relay relay;
 TextView shareButton;
 void stopShare(){
  if(relay!=null){relay.close();relay=null;}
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
 void remote(){
  LinearLayout l=box(1);EditText url=new EditText(this),key=new EditText(this);
  url.setHint("https://你的网关域名");url.setSingleLine();url.setText(prefs.getString("gateway",""));
  key.setHint("设备连接密钥");key.setSingleLine();key.setInputType(129);l.addView(url);l.addView(key);
  new AlertDialog.Builder(this).setTitle("连接私有 HTTPS 网关").setView(l)
   .setMessage("仅使用自己信任的 Paper 网关。密钥不保存在手机上。")
   .setPositiveButton("连接",(d,i)->{String base=url.getText().toString().trim();if(!base.isEmpty())connect(base,key.getText().toString().trim());})
   .setNegativeButton("取消",null).show();
 }
 void showAccess(Mcp m){
  if(m!=mcp)return;
  String endpoint=relay==null?Mcp.URL:relay.base+"/mcp";
  AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle("已共享第 "+(page+1)+" 页")
   .setMessage(endpoint+(relay==null?"\n\n使用 Bearer 令牌，仅限同设备客户端。":"\n\n请在客户端使用网关的独立访问令牌。"))
   .setPositiveButton("关闭窗口",null).setNegativeButton("停止共享",(d,i)->stopShare());
  if(relay==null)b.setNeutralButton("复制令牌",(d,i)->{
   android.content.ClipData clip=ClipData.newPlainText("Paper MCP",m.token);
   android.os.PersistableBundle flags=new android.os.PersistableBundle();flags.putBoolean("android.content.extra.IS_SENSITIVE",true);clip.getDescription().setExtras(flags);
   getSystemService(ClipboardManager.class).setPrimaryClip(clip);msg("令牌已复制，请勿公开");
  });b.show();
 }
 void connect(String url,String key){
  stopShare();File source=copy;int pg=page;int token=version;Bitmap image=preview;
  class Target implements Mcp.Target{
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
    String desc;Bitmap pic=null;boolean remove=n.equals("delete_layer"),edit=n.equals("edit_layer"),replace=n.equals("replace_text");
    if(replace)desc="原文  "+Engine.text(source,pg,-1,null,null).get(id)+"\n改为  "+txt;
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
    Bitmap photo=pic;String summary=desc;
    state="pending";
    runOnUiThread(()->{
     if(token!=version||owner!=mcp)return;
     AlertDialog.Builder dialog=new AlertDialog.Builder(Home.this).setTitle("MCP 修改建议 · 第 "+(pg+1)+" 页").setMessage(summary);
     if(photo!=null){ImageView sample=new ImageView(Home.this);sample.setAdjustViewBounds(true);sample.setMaxHeight(dp(180));sample.setImageBitmap(photo);dialog.setView(sample);}
     dialog.setOnCancelListener(d->state="rejected").setNegativeButton("拒绝",(d,i)->state="rejected")
      .setPositiveButton(remove||replace?"应用":"调整位置",(d,i)->{
       if(token!=version||owner!=mcp){msg("授权已过期");return;}
       stopShare();
       if(remove)change((s,p,out)->Engine.remove(s,p,id,out));
       else if(replace)change((s,p,out)->Engine.text(s,p,id,txt,out));
       else if(edit)remake(source,pg,id,photo==null?txt:null,a);
       else mark(photo==null?txt:null,photo,source,a);
      }).show();
    });
    return "pending: confirm on phone. Approval ends this page session.";
   }
  }
  Target t=new Target();Mcp m=new Mcp(t);t.owner=m;mcp=m;shareButton.setText("连接中");
  Runnable ready=()->runOnUiThread(()->{if(mcp==m){shareButton.setText("共享中");showAccess(m);}});
  Runnable error=()->runOnUiThread(()->{if(mcp==m){stopShare();msg("连接失败，请检查地址、密钥或端口");}});
  if(url.isEmpty())m.start(ready,error);
  else try{relay=new Relay(url,key,m);prefs.edit().putString("gateway",url).apply();relay.start(ready,error);}catch(Exception e){error.run();}
  shareButton.postDelayed(()->{if(mcp==m){stopShare();msg("共享已自动到期");}},15*60*1000);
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
    String[] a=Engine.text(f,p,-1,null,null).toArray(new String[0]);
    runOnUiThread(()->{
     if(version!=v)return;
     if(a.length==0){msg("未找到可直接修改的文本，请使用添加文字");return;}
     new AlertDialog.Builder(this).setTitle("选择本页文字片段").setItems(a,(d,i)->input(a[i],s->change((src,n,out)->Engine.text(src,n,i,s,out)))).show();
    });
   }catch(Exception|OutOfMemoryError e){runOnUiThread(()->msg("本页不支持直接改字"));}
  });
 }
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
  editing=true;hidden=false;background=base;LinearLayout l=screen();LinearLayout top=box(0);l.addView(top);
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
 public void onBackPressed(){if(hidden&&board!=null)toggleBars();else if(select&&!editing&&current!=null&&preview!=null){select=false;styleSelect();board.invalidate();}else if(current!=null)leave();else super.onBackPressed();}
 protected void onDestroy(){stopShare();version++;work.execute(()->{for(File f:temps)f.delete();new File(getCacheDir(),session+".pdf").delete();});work.shutdown();super.onDestroy();}
}
