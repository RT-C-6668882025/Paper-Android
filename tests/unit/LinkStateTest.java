package studio.paper.workspace;
import org.junit.Test;
import static org.junit.Assert.*;

public class LinkStateTest {
 @Test public void showsOnlyFreshResponsesAsReady(){
  assertEquals("未配对",LinkState.label(false,"ready",1));
  assertEquals("正在连接",LinkState.label(true,"connecting",-1));
  assertEquals("重连中",LinkState.label(true,"ready",-1));
  assertEquals("已就绪",LinkState.label(true,"ready",19999));
  assertEquals("重连中",LinkState.label(true,"ready",20000));
  assertEquals("配对已失效",LinkState.label(true,"revoked",0));
  assertEquals("AI 正在操作",LinkState.label(true,"working",100));
  assertEquals("重连中",LinkState.label(true,"reconnecting",100));
 }
}
