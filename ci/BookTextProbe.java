package studio.paper.workspace;
import java.io.*;
import org.json.*;
import static studio.paper.workspace.Mcp.obj;

final class BookTextProbe {
 static void check(boolean ok){if(!ok)throw new AssertionError("Book text");}
 static void deny(Mcp.Library lib,String name,JSONObject a)throws Exception{
  try{lib.call(name,a);throw new AssertionError(name);}catch(SecurityException expected){}
 }
 static void run(android.content.Context ctx)throws Exception{
  File root=new File(ctx.getCacheDir(),"book-"+java.util.UUID.randomUUID());check(root.mkdirs());
  Mcp.Library l=new Mcp.Library(root,true,null,"英语"),ro=new Mcp.Library(root,false,null,"英语");
  String body="# Test\n\n中文 é あ 😀\n";
  JSONObject a=obj("book","英语","operation_id","new1","title","第一课","content",body);
  deny(ro,"create_document",a);
  deny(new Mcp.Library(root,true,null,"其他"),"create_document",a);
  l.textApi.approval=(s,t)->false;deny(l,"create_document",a);
  l.textApi.approval=(s,t)->true;
  String id=l.call("create_document",a).getString("document_id");
  check(l.call("create_document",a).getBoolean("replayed"));
  JSONObject ref=obj("document_id",id);
  check(ro.call("read_text",ref).getString("content").equals(body));
  File pdf=l.existing(id).currentPdf();
  check(pdf.length()>0&&new File(pdf.getParentFile(),"document.md").length()==BookText.bytes(body));
  JSONObject append=obj("document_id",id,"expected_revision",1,"operation_id","append1","content","END");
  l.call("append_text",append);l.call("append_text",append);
  check(ro.call("read_text",ref).getString("content").equals(body+"END"));
  check(l.call("append_text",append.put("operation_id","append2")).getString("status").equals("conflict"));
  for(int i=0;i<2;i++)l.call("write_chunk",obj("upload_id","u","operation_id","part"+i,"index",i,"content","段"+i));
  String other=l.call("finish_document",obj("book","英语","title","分段","upload_id","u","count",2,"operation_id","finish")).getString("document_id");
  check(ro.call("read_text",obj("document_id",other)).getString("content").equals("段0段1"));
  File testRoot=new File(new File(ctx.getFilesDir(),"composer"),"probe-"+java.util.UUID.randomUUID());
  check(testRoot.mkdirs());
  android.content.SharedPreferences grants=BookLink.grants(ctx);
  check(grants.getAll().isEmpty());
  try{
   BookLink link=new BookLink();
   {
    RecognitionRequest photo=new RecognitionRequest(null,testRoot.getName(),"original",0,0,"selection","YWJj",new JSONArray(),null);
    check(RecognitionRequest.offer(photo));
    JSONObject input=obj("task_id",photo.id),call=obj("name","read_recognition_image","arguments",input);
    try{
     JSONObject image=link.execute(ctx,call).getJSONObject("response").getJSONObject("result");
     check(RecognitionRequest.canSend(image)&&"YWJj".equals(image.getString("image_base64")));
     for(String field:new String[]{"book","workspace_id"}){
      input.put(field,"private");check(link.execute(ctx,call).getJSONObject("response").has("error"));input.remove(field);
     }
     input.put("task_id","wrong");check(link.execute(ctx,call).getJSONObject("response").has("error"));
     input.put("task_id",photo.id);call.put("name","list_recognition_requests");check(link.execute(ctx,call).getJSONObject("response").has("error"));
     call.put("name","submit_recognition");input.put("text","识别");
     for(int i=0;i<2;i++)check(link.execute(ctx,call).getJSONObject("response").getJSONObject("result").getInt("changed_count")==0);
     check(!RecognitionRequest.canSend(image));input.put("text","改写");check(link.execute(ctx,call).getJSONObject("response").has("error"));
     call.put("name","read_recognition_image");check(link.execute(ctx,call).getJSONObject("response").has("error"));
     RecognitionRequest.endSession();check(!RecognitionRequest.offer(photo));check(link.execute(ctx,call).getJSONObject("response").has("error"));
     check(grants.getAll().isEmpty());
    }finally{RecognitionRequest.discard(photo);}
   }
   grants.edit().putString("root",testRoot.getAbsolutePath()).putInt("book:英语",3).putInt("book:日语",1).apply();
   check("完全编辑".equals(AiAccess.mode(grants,testRoot,"英语")));
   check("只读".equals(AiAccess.mode(grants,testRoot,"日语")));
   check("私密".equals(AiAccess.mode(grants,testRoot,"未授权")));
   check(AiAccess.summary(grants,testRoot,null).startsWith("2 项"));
   check(AiAccess.summary(grants,new File(testRoot,"different"),null).contains("其他工作区"));
   JSONObject list=obj("name","list_books","arguments",obj());
   check(link.execute(ctx,list).getJSONObject("response").getJSONObject("result").getJSONArray("items").length()==2);
   RecognitionRequest task=new RecognitionRequest("英语",testRoot.getName(),"original",0,3,"selection","YWJj",new JSONArray(),null);
   check(RecognitionRequest.offer(task));
   try{
    JSONObject query=obj("book","英语","task_id",task.id);
    JSONObject request=obj("name","read_recognition_image","arguments",query);
    check("YWJj".equals(link.execute(ctx,request).getJSONObject("response").getJSONObject("result").getString("image_base64")));
    query.put("book","日语");check(link.execute(ctx,request).getJSONObject("response").has("error"));
    query.put("book","英语").put("task_id","wrong");check(link.execute(ctx,request).getJSONObject("response").has("error"));
    query.put("task_id",task.id).put("text","候选原文");request.put("name","submit_recognition");
    for(int round=0;round<2;round++)check(link.execute(ctx,request).getJSONObject("response").getJSONObject("result").getInt("changed_count")==0);
    query.put("text","覆盖");check(link.execute(ctx,request).getJSONObject("response").has("error"));
    request.put("name","read_recognition_image");check(link.execute(ctx,request).getJSONObject("response").has("error"));
   }finally{RecognitionRequest.discard(task);}
   android.graphics.Bitmap pixels=android.graphics.Bitmap.createBitmap(40,40,android.graphics.Bitmap.Config.ARGB_8888);
   pixels.eraseColor(android.graphics.Color.BLACK);
   android.graphics.Path region=new android.graphics.Path();region.moveTo(0,0);region.lineTo(40,0);region.lineTo(0,40);region.close();
   android.graphics.Bitmap masked=RecognitionPanel.masked(pixels,new android.graphics.RectF(0,0,1,1),region);
   check(masked.getPixel(3,3)==android.graphics.Color.BLACK&&masked.getPixel(35,35)==android.graphics.Color.WHITE);
   masked.recycle();pixels.recycle();
   Mcp.Library old=link.library(ctx,"英语");
   deny(link.library(ctx,"日语"),"create_document",a.put("book","日语"));
   grants.edit().remove("book:英语").apply();link.clear();
   deny(old,"list_books",obj());
   check(link.execute(ctx,list).getJSONObject("response").getJSONObject("result").getJSONArray("items").length()==1);
   JSONArray fullCatalog=BookLink.tools(testRoot),basicCatalog=BookLink.basicTools(fullCatalog);
   check(basicCatalog.length()>=20&&basicCatalog.length()+3==fullCatalog.length());
   for(int j=0;j<basicCatalog.length();j++)check(!RecognitionRequest.handles(basicCatalog.getJSONObject(j).getString("name")));
   int[] calls={0};
   BookLink.pair(fullCatalog,items->{calls[0]++;if(items==fullCatalog)throw new BookLink.RelayError(400);check(items.toString().equals(basicCatalog.toString()));return obj();});
   check(calls[0]==2);
   BookLink.pair(fullCatalog,items->{calls[0]++;check(items==fullCatalog);return obj();});
   check(calls[0]==3);
   try{BookLink.pair(fullCatalog,items->{calls[0]++;throw new BookLink.RelayError(403);});throw new AssertionError("pairing denied");}
   catch(BookLink.RelayError rejected){check(calls[0]==4&&rejected.code==403);}
   JSONObject create=obj("name","create_book","arguments",obj("book","资料","workspace_id",testRoot.getName(),"operation_id","op1"));
   check(link.execute(ctx,create).getJSONObject("response").has("error"));
   grants.edit().putBoolean("manage",true).apply();
   JSONObject book=link.execute(ctx,create).getJSONObject("response").getJSONObject("result");
   check(link.execute(ctx,create).getJSONObject("response").getJSONObject("result").getBoolean("replayed"));
   String page=link.library(ctx,"资料").call("create_document",obj("book","资料","operation_id","d1","title","课文","content","hi")).getString("document_id");
   JSONObject edit=obj("book","资料","document_id",page,"expected_revision",1,"action","insert","text","two","block_id","","index",1,"operation_id","e1");
   check(TreeTools.page(link.library(ctx,"资料"),"edit_blocks",edit).getInt("revision")==2);
   check(link.library(ctx,"资料").call("read_text",obj("document_id",page)).getString("content").equals("hi\ntwo"));
   JSONObject change=obj("workspace_id",testRoot.getName(),"book_id",book.getString("book_id"),"expected_revision",1,"operation_id","op2","book","新资料");
   for(String action:new String[]{"rename_book","delete_book","restore_book"}){
    JSONObject r=link.execute(ctx,obj("name",action,"arguments",change)).getJSONObject("response").getJSONObject("result");
    check(r.getString("book_id").equals(book.getString("book_id")));
    change.put("expected_revision",r.getLong("revision")).put("operation_id",action);
    if(action.equals("delete_book")){try{link.library(ctx,"新资料");throw new AssertionError();}catch(IOException expected){}}
   }
   Mcp.Library lib=link.library(ctx,"新资料");
   check(lib.existing(page).id.equals(page));
   JSONObject tags=obj("document_id",page,"expected_revision",2,"operation_id","tagset","tags","阅读, 英语");
   check(TreeTools.page(lib,"set_page_tags",tags).getLong("revision")==3);
   JSONArray labels=BookTags.run(lib,"list_tags",obj()).getJSONArray("items");
   check(labels.length()==2);
   JSONObject tag=labels.getJSONObject(0);String tid=tag.getString("tag_id");
   check(BookTags.run(lib,"pages_by_tag",obj("tag_id",tid)).getJSONArray("items").length()==1);
   BookTags.run(lib,"rename_tag",obj("tag_id",tid,"name","学习","operation_id","tagrename","expected_revision",1));
   check(lib.existing(page).get().getJSONArray("tags").toString().contains("学习"));
   BookTags.run(lib,"delete_tag",obj("tag_id",tid,"operation_id","tagdelete","expected_revision",2));
   check(lib.existing(page).get().getJSONArray("tags").length()==1);
   JSONObject chunk=obj("upload_id","resume","operation_id","c1","index",0,"content","~~~java\n# literal\n~~~");
   lib.call("write_chunk",chunk);link.clear();lib=link.library(ctx,"新资料");
   check(lib.textApi.progress(chunk).getInt("next_index")==1);
   JSONObject finish=obj("book","新资料","operation_id","f1","upload_id","resume","title","代码","count",1,"sha256","bad");
   check(lib.call("finish_document",finish).getString("status").equals("conflict"));
   finish.put("sha256",BookText.checksum(chunk.getString("content")));
   String code=lib.call("finish_document",finish).getString("document_id");
   check(lib.existing(code).get().getJSONArray("layout").toString().contains("code:# literal"));
   check(lib.textApi.progress(chunk).getInt("next_index")==0);
   JSONObject v=obj("document_id",page,"revision",1,"operation_id","rollback","expected_revision",3);
   check(PageHistory.call(lib,"compare_revision",v).getString("diff").contains("two"));
   check(PageHistory.call(lib,"restore_revision",v).getLong("revision")==4);
   check(lib.existing(page).markdown().equals("hi"));
   check(lib.existing(page).get().getJSONArray("tags").length()==1);
   JSONArray batch=new JSONArray().put(obj("document_id",page,"expected_revision",4)).put(obj("document_id",code,"expected_revision",1));
   check(PageBatch.apply(lib,obj("action","order","items",batch,"operation_id","order")).getInt("changed_count")==2);
   check(PageBatch.apply(lib,obj("action","trash","items",batch,"operation_id","trash")).getInt("changed_count")==2);
   check(lib.trashed(page)&&lib.trashed(code));
   check(PageBatch.apply(lib,obj("action","restore","items",batch,"operation_id","recover")).getInt("changed_count")==2);
   check(!lib.trashed(page)&&!lib.trashed(code));
   // Simulate a pre-ID head and ensure that reusing a name cannot adopt its contents.
   PaperEditor.Document legacy=lib.existing(page);
   JSONObject oldHead=PaperEditor.read(legacy.head);oldHead.remove("book_id");
   oldHead.put("library_name","资料");PaperEditor.write(legacy.head,oldHead.toString().getBytes("UTF-8"));
   JSONObject fresh=Catalog.manage(ctx,testRoot,"create_book",obj("operation_id","reuseAlias","book","资料"),true);
   check(!fresh.getString("book_id").equals(book.getString("book_id")));
   check(legacy.get().getString("book_id").equals(book.getString("book_id")));
   JSONObject moved=Catalog.manage(ctx,testRoot,"rename_book",obj("operation_id","renameA","book_id",fresh.getString("book_id"),"expected_revision",1,"book","临时"),true);
   Catalog.manage(ctx,testRoot,"rename_book",obj("operation_id","renameB","book_id",fresh.getString("book_id"),"expected_revision",moved.getLong("revision"),"book","资料"),true);
   JSONObject deletedBook=Catalog.manage(ctx,testRoot,"delete_book",obj("operation_id","trashBook","book_id",book.getString("book_id"),"expected_revision",change.getLong("expected_revision")),true);
   JSONObject replacement=Catalog.manage(ctx,testRoot,"create_book",obj("operation_id","reuseTrash","book","新资料"),true);
   check(!replacement.getString("book_id").equals(book.getString("book_id"))&&!grants.contains("book:新资料"));
   check(TreeTools.list(ctx,link,true).getJSONArray("items").length()==1);
   try{legacy.get();throw new AssertionError("deleted book visible");}catch(SecurityException ok){}
   JSONObject restoreArgs=obj("operation_id","collision","book_id",book.getString("book_id"),"expected_revision",deletedBook.getLong("revision"));
   try{Catalog.manage(ctx,testRoot,"restore_book",restoreArgs,true);throw new AssertionError("merged books");}catch(IllegalArgumentException ok){}
   Catalog.manage(ctx,testRoot,"restore_book",restoreArgs.put("operation_id","restoreAs").put("book","恢复资料"),true);
   check("恢复资料".equals(legacy.get().getString("library_name"))&&grants.getInt("book:恢复资料",0)==3&&!grants.contains("book:新资料"));
   check(link.library(ctx,"恢复资料").existing(page).get().getJSONArray("tags").length()==1);
   check(link.execute(ctx,obj("name","create_workspace","arguments",obj("operation_id","s","name","测试"))).getJSONObject("response").has("error"));
   grants.edit().putBoolean("spaces",true).putString("initial",testRoot.getName()).apply();
   check(Spaces.run(ctx,"list_workspaces",obj()).getJSONArray("items").length()==1);
   try{Spaces.run(ctx,"switch_workspace",obj("workspace_id","private","operation_id","w"));throw new AssertionError();}catch(SecurityException expected){}
   check(link.execute(ctx,obj("name","list_documents","arguments",obj("book","新资料","workspace_id","private"))).getJSONObject("response").has("error"));
  }finally{grants.edit().clear().apply();testRoot.delete();}
  new Mcp(l).close();deny(l,"read_text",ref);
 }
}
