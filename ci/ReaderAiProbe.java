package studio.paper.workspace;

import java.nio.charset.StandardCharsets;
import org.json.*;

final class ReaderAiProbe {
 static void check(boolean ok){if(!ok)throw new AssertionError("reader API contract");}
 static void run(Probe p,Home h)throws Exception{
  StringBuilder text=new StringBuilder();
  for(int i=0;i<1000;i++)text.append("中文原文𠮷 and a paragraph. ");
  ReaderContext c=new ReaderContext(text.toString(),4096);
  for(int i=0;i<30;i++)c.remember("Question"+i,"Answer"+i);
  ReaderContext.Plan plan=c.plan("最后的问题",false);
  check(c.history.size()==12&&plan.cost()<=plan.budget&&plan.output+plan.budget<4096&&plan.shortened);
  check(plan.messages.toString().contains("Answer29")&&!plan.messages.toString().contains("Question10"));
  check(plan.messages.getJSONObject(plan.messages.length()-1).getString("content").equals("最后的问题"));
  boolean rejected=false;
  try{c.plan("翻译",true);}catch(IllegalArgumentException ex){rejected=true;}
  check(rejected);
  ReaderContext small=new ReaderContext("sample",8192);
  small.remember("other","private answer");
  ReaderContext.Plan translation=small.plan("翻译",true);
  check(!translation.messages.toString().contains("private answer")&&!translation.shortened);
  String result=ReaderContext.call(new PaperModelClient.Config("https://example.invalid/v1/chat/completions","demo","fake-key"),translation,(cfg,bytes)->{
   try{
    String raw=new String(bytes,StandardCharsets.UTF_8);
    JSONObject body=new JSONObject(raw);
    check(!raw.contains("fake-key")&&!body.has("tools")&&body.getString("model").equals("demo")&&body.getInt("max_tokens")==2048);
    return "{\"choices\":[{\"message\":{\"content\":\"译文\"}}]}".getBytes(StandardCharsets.UTF_8);
   }catch(Exception e){throw new java.io.IOException(e);}
  });
  check(result.equals("译文"));
  ReaderAI[] ai={null};
  p.runOnMainSync(()->{ai[0]=new ReaderAI(h,"This is an example.","选中文字");ai[0].show();});
  p.waitForIdleSync();Thread.sleep(250);
  p.runOnMainSync(()->{
   ReaderAI a=ai[0];android.view.View root=a.panel.getWindow().getDecorView();
   check(p.seek(root,"解释")!=null&&p.seek(root,"AI 翻译")!=null&&p.seek(root,"总结")!=null);
   p.seek(root,"解释").performClick();check(a.input.length()>0&&a.send.isEnabled());
   p.captureView(root,"READER_AI");
   a.panel.dismiss();
  });
 }
}
