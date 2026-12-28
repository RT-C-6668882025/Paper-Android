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
import android.graphics.drawable.GradientDrawable;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public class Home extends Activity {
 final ExecutorService work=Executors.newSingleThreadExecutor();
 SharedPreferences prefs;
 ContentResolver cr;
 int version,page,count;
 Uri root,current;
 LinearLayout list;
 String title;
 File copy; final String session=UUID.randomUUID().toString();

 int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
 LinearLayout box(int dir){
  LinearLayout l=new LinearLayout(this);l.setOrientation(dir);l.setGravity(Gravity.CENTER_VERTICAL);return l;
 }
 TextView label(String s,int size){
  TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(0xff183a33);
  t.setPadding(dp(12),dp(14),dp(12),dp(14));t.setGravity(Gravity.CENTER_VERTICAL);
  if(size>19)t.setTypeface(Typeface.DEFAULT_BOLD);return t;
 }
 TextView action(String s,Runnable r){
  TextView t=label(s,16);t.setGravity(Gravity.CENTER);t.setTextColor(0xff086750);t.setOnClickListener(v->r.run());
  t.setBackgroundResource(android.R.drawable.list_selector_background);return t;
 }
 void primary(TextView t){
  GradientDrawable g=new GradientDrawable();g.setColor(0xff116955);g.setCornerRadius(dp(16));t.setBackground(g);t.setTextColor(Color.WHITE);
 }
 void cell(LinearLayout bar,View t){bar.addView(t,new LinearLayout.LayoutParams(0,-2,1));}
 void fill(LinearLayout l,View t){l.addView(t,new LinearLayout.LayoutParams(-1,0,1));}
 LinearLayout screen(){stopShare();
  version++;LinearLayout l=box(1);l.setBackgroundColor(0xfff8faf7);int p=dp(14);l.setPadding(p,p,p,p);setContentView(l);return l;
 }
 void msg(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
 public void onCreate(Bundle b){
  super.onCreate(b);com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(getApplicationContext());prefs=getSharedPreferences("paper",0);cr=getContentResolver();
  getWindow().setStatusBarColor(0xff116955);home();
 }
 String name(Uri u){
  try(Cursor c=cr.query(u,new String[]{"_display_name"},null,null,null)){
   if(c!=null&&c.moveToFirst()&&c.getString(0)!=null)return c.getString(0);
  }catch(Exception ignored){}return "文档";
 }
 void home(){
  current=null;preview=null;undo.clear();dirty=false;
  String key=prefs.getString("root","");root=key.isEmpty()?null:Uri.parse(key);
  LinearLayout l=screen();int token=version;
  TextView choose=action("切换工作区  ▾",this::spaces);l.addView(choose);
  TextView head=label(root==null?"纸页":prefs.getString("name"+root,"我的工作区"),27);l.addView(head);
  ScrollView sc=new ScrollView(this);list=box(1);sc.addView(list);fill(l,sc);
  LinearLayout bar=box(0);l.addView(bar);
  cell(bar,action("打开 PDF",()->pick(2)));
  TextView add=action("＋ 新建 PDF",this::create);primary(add);cell(bar,add);
  if(root==null){
   list.addView(label("选择一个文件夹作为工作区，或直接打开一份 PDF。",16));
   TextView t=action("选择工作区",()->pick(1));primary(t);list.addView(t);
   list.addView(label("云盘未提供文件夹入口时，请使用「打开 PDF」。",14));return;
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
     list.removeAllViews();list.addView(label(rows.size()+" 份 PDF · 当前文件夹",14));
     if(rows.isEmpty())list.addView(label("这里还没有 PDF。可新建文件或切换工作区。",16));
     for(Entry e:rows){
      TextView t=action(e.n,()->open(e.u));t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);list.addView(t);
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
  new AlertDialog.Builder(this).setTitle("工作区").setItems(names.toArray(new String[0]),(d,i)->{
   if(i==ids.size())pick(1);else{prefs.edit().putString("root",ids.get(i)).apply();home();}
  }).show();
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
 void render(){preview=null;
  LinearLayout l=screen();int token=version,index=page;File f=copy;
  prefs.edit().putInt("pos"+current,page).apply();
  LinearLayout top=box(0);l.addView(top);top.addView(action("‹ 返回",this::leave));TextView n=label(title,15);n.setSingleLine();cell(top,n);shareButton=action("MCP",this::share);top.addView(shareButton);top.addView(action("编辑",this::editor));top.addView(action("另存",this::export));
  ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.FIT_CENTER);fill(l,img);
  LinearLayout bar=box(0);l.addView(bar);cell(bar,action("上一页",()->{if(page>0){page--;render();}}));cell(bar,action((page+1)+" / "+count,()->jump()));cell(bar,action("下一页",()->{if(page+1<count){page++;render();}}));
  work.execute(()->{
   try(PdfRenderer pdf=reader(f);PdfRenderer.Page p=pdf.openPage(index)){
    float s=2400f/Math.max(p.getWidth(),p.getHeight());
    Bitmap b=Bitmap.createBitmap(Math.max(1,Math.round(p.getWidth()*s)),Math.max(1,Math.round(p.getHeight()*s)),Bitmap.Config.ARGB_8888);
    b.eraseColor(Color.WHITE);p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
    runOnUiThread(()->{if(token==version){preview=b;img.setImageBitmap(b);}else b.recycle();});
   }catch(Exception e){runOnUiThread(()->msg("此页渲染失败")); }
  });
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
 void leave(){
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
    runOnUiThread(()->{if(copy==f)dirty=false;msg("已另存为 PDF");});
   }catch(Exception ex){runOnUiThread(()->msg("另存失败，请选择其他位置"));}
  });
 }
 interface Edit{void apply(File src,int p,File dest)throws Exception;}
 void change(Edit job){stopShare();
  File old=copy;int p=page;int token=++version;msg("正在应用修改…");
  work.execute(()->{
   try{
    File next=File.createTempFile("edit",".pdf",getCacheDir());temps.add(next);
    job.apply(old,p,next);
    try(PdfRenderer pdf=reader(next);PdfRenderer.Page check=pdf.openPage(p)){
     if(check.getWidth()<1)throw new IOException();
    }
    runOnUiThread(()->{if(token==version){undo.push(old);copy=next;dirty=true;editing=false;render();}});
   }catch(Exception|OutOfMemoryError e){runOnUiThread(()->msg("修改失败，可能缺少字形或文件受限。原件未变。"));}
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
  if(mcp!=null){showAccess(mcp);return;}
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
 void editor(){
  String[] labels={"修改原文","添加文字","手写圈画","插入图片","撤销上一步","另存 PDF","管理本页图层"};
  new AlertDialog.Builder(this).setTitle("第 "+(page+1)+" 页").setItems(labels,(d,k)->{
   if(k==5){export();return;}
   if(k==4){if(!undo.isEmpty()){copy=undo.pop();dirty=true;render();}else msg("没有可撤销的修改");return;}
   if(preview==null){msg("请等待页面显示");return;}
   if(k==6)layers();if(k==0)lines();
   if(k==1)input("",s->{if(!s.isEmpty())mark(s,null);});
   if(k==2)mark(null,null);
   if(k==3)startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE),5);
  }).show();
 }
 void input(String value,java.util.function.Consumer<String> fn){
  EditText field=new EditText(this);field.setText(value);field.setSingleLine();
  new AlertDialog.Builder(this).setTitle(value.isEmpty()?"添加文字":"修改原文 · 沿用原字体").setView(field)
   .setMessage(value.isEmpty()?"输入后拖动到指定位置":"建议保持相近长度，修改后检查是否重叠。")
   .setPositiveButton("确定",(d,i)->fn.accept(field.getText().toString())).setNegativeButton("取消",null).show();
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
     new AlertDialog.Builder(this).setTitle("本页图层").setItems(names,(dlg,id)->{
      org.json.JSONObject o=arr.optJSONObject(id);
      boolean ink="ink".equals(o.optString("kind"));
      new AlertDialog.Builder(this).setTitle(names[id]).setItems(ink?new String[]{"删除"}:new String[]{"重新编辑","删除"},(d,k)->{
       if(ink||k==1)change((src,n,out)->Engine.remove(src,n,id,out));
       else if(o.has("text"))input(o.optString("text"),s->{if(!s.isEmpty())remake(f,p,id,s,o);});
       else remake(f,p,id,null,o);
      }).show();
     }).show();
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
  editing=true;LinearLayout l=screen();LinearLayout top=box(0);l.addView(top);
  boolean pen=text==null&&photo==null;
  int w=preview.getWidth(),h=preview.getHeight();
  Bitmap layer=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
  Canvas c=new Canvas(layer);Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
  paint.setStrokeWidth(w/240f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setColor(pen?0xffd24a36:0xff183a33);
  ImageView view=new ImageView(this);
  view.setImageDrawable(new Layer(getResources(),preview,layer));
  float[] xy={(float)meta.optDouble("x",.12)*w,(float)meta.optDouble("y",.32)*h,(float)meta.optDouble("size",1)};
  Runnable draw=()->{
   if(!pen){
    layer.eraseColor(Color.TRANSPARENT);
    if(photo!=null){
     float size=w*.38f*xy[2];c.drawBitmap(photo,null,new RectF(xy[0],xy[1],xy[0]+size,xy[1]+size*photo.getHeight()/photo.getWidth()),paint);
    }else{paint.setTextSize(w*.03f*xy[2]);c.drawText(text,xy[0],xy[1],paint);}
   }
   view.invalidate();
  };
  draw.run();
  view.setOnTouchListener((a,e)->{
   Matrix inv=new Matrix();if(!view.getImageMatrix().invert(inv))return true;
   float[] q={e.getX(),e.getY()};inv.mapPoints(q);
   if(pen&&e.getActionMasked()==MotionEvent.ACTION_MOVE)c.drawLine(xy[0],xy[1],q[0],q[1],paint);
   if(pen&&e.getActionMasked()==MotionEvent.ACTION_DOWN)c.drawPoint(q[0],q[1],paint);
   xy[0]=q[0];xy[1]=q[1];draw.run();return true;
  });
  cell(top,action("取消",this::leave));cell(top,action("应用",()->change((s,p,f)->Engine.overlay(base,p,layer,f,new org.json.JSONObject().put("kind",pen?"ink":text!=null?"text":"image").put("text",text).put("x",xy[0]/w).put("y",xy[1]/h).put("size",xy[2]).toString(),photo))));
  fill(l,view);
  if(pen)l.addView(action("清空本次笔迹",()->{layer.eraseColor(0);view.invalidate();}));
  else{
   l.addView(label("拖动定位 · 滑动调整大小",14));
   SeekBar bar=new SeekBar(this);bar.setMax(180);bar.setProgress((int)(xy[2]*100)-20);l.addView(bar);
   bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
    public void onProgressChanged(SeekBar b,int i,boolean user){xy[2]=(i+20)/100f;draw.run();}
    public void onStartTrackingTouch(SeekBar b){}
    public void onStopTrackingTouch(SeekBar b){}
   });
  }
 }
 static class Layer extends android.graphics.drawable.Drawable{
  Bitmap base,overlay;
  Layer(android.content.res.Resources r,Bitmap b,Bitmap o){base=b;overlay=o;}
  public int getIntrinsicWidth(){return base.getWidth();}
  public int getIntrinsicHeight(){return base.getHeight();}
  public void draw(Canvas c){c.drawBitmap(base,null,getBounds(),null);c.drawBitmap(overlay,null,getBounds(),null);}
  public void setAlpha(int a){}
  public void setColorFilter(ColorFilter f){}
  public int getOpacity(){return PixelFormat.OPAQUE;}
 }
 public void onBackPressed(){if(current!=null)leave();else super.onBackPressed();}
 protected void onDestroy(){stopShare();version++;work.execute(()->{for(File f:temps)f.delete();new File(getCacheDir(),session+".pdf").delete();});work.shutdown();super.onDestroy();}
}
