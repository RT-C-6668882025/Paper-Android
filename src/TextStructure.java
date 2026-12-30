package studio.paper.workspace;

import java.util.*;
import org.json.*;

/** Source-based hints. Never change block text, line breaks or anchors. */
final class TextStructure {
 static boolean continues(int page,String key,int previousPage,String previous){
  return page==previousPage&&!key.isEmpty()&&key.equals(previous);
 }
 static void annotate(JSONArray blocks,JSONObject sources)throws JSONException{
  String previous="",group="";
  int previousPage=-1;
  for(int i=0;i<blocks.length();i++){
   JSONObject b=blocks.getJSONObject(i);
   JSONArray refs=b.getJSONArray("sources");
   JSONObject a=refs.length()==1?sources.optJSONObject(refs.getString(0)):null;
   String key=a==null?"":a.optString("source_block","");
   if(key.isEmpty()){previous="";continue;}
   int page=a.getInt("page");
   if(!continues(page,key,previousPage,previous))group=b.getString("block_id");
   b.put("recognized_role",key.startsWith("heading:")?"heading":"body").put("recognized_paragraph",group).put("original_page",page);
   previous=key;
   previousPage=page;
  }
 }
}
