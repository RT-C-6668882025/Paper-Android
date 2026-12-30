package studio.paper.workspace;

import java.util.*;
import org.json.*;

/** Source-based hints. Never change block text, line breaks or anchors. */
final class TextStructure {
 static final class Row {
  final String text;
  final double left,top,right,bottom;
  Row(String s,double l,double t,double r,double b){
   text=s.trim();left=l;top=t;right=r;bottom=b;
  }
  double height(){return bottom-top;}
  boolean numbered(){return text.matches("^(?:[0-9０-９]{1,4}[.．、)）]|[（(][0-9０-９]+[）)]|[•●▪]).*");}
  boolean heading(double normal,boolean isolated){
   if(text.isEmpty()||text.length()>80||numbered()||text.matches(".*[。！？；;，,]$"))return false;
   if(text.matches("(?i)^(?:第[一二三四五六七八九十百千零〇0-9]+[章节篇部]|(?:chapter|unit|lesson|part)\\s+[0-9IVX]+\\b).*"))
    return isolated||height()>=normal*1.15;
   return height()>=normal*1.38 && isolated;
  }
  boolean follows(Row prev,double normal){
   if(prev==null||numbered())return false;
   double gap=top-prev.bottom;
   return gap>=-normal*.25 && gap<=normal*.95 &&
    Math.abs(left-prev.left)<=Math.max(.025,normal*1.5) &&
    Math.min(right,prev.right)>Math.max(left,prev.left);
  }
 }
 static int[] groups(List<Row> rows){
  // Negative group numbers denote headings. Zero means no reliable source.
  ArrayList<Double> heights=new ArrayList<>();
  for(Row r:rows)if(r!=null)heights.add(r.height());
  int[] ids=new int[rows.size()];
  if(heights.isEmpty())return ids;
  Collections.sort(heights);double normal=heights.get((heights.size()-1)/2);
  int seq=0;Row prev=null;
  for(int i=0;i<rows.size();i++){
   Row r=rows.get(i);
   if(r==null){prev=null;continue;}
   boolean heading=r.heading(normal,prev==null||r.top-prev.bottom>normal*.65);
   if(heading||!r.follows(prev,normal))seq++;
   ids[i]=heading?-seq:seq;
   prev=heading?null:r;
  }
  return ids;
 }
 static void annotate(JSONArray blocks,JSONObject sources)throws JSONException{
  int start=0;
  while(start<blocks.length()){
   ArrayList<Row> rows=new ArrayList<>();int page=-1;
   for(int i=start;i<blocks.length();i++){
    JSONObject b=blocks.getJSONObject(i);JSONArray refs=b.getJSONArray("sources");
    JSONObject a=refs.length()==1?sources.optJSONObject(refs.getString(0)):null;
    if(a==null){rows.add(null);continue;}
    int p=a.getInt("page");
    if(page!=-1&&p!=page)break;
    page=p;
    JSONArray box=a.getJSONArray("rects").optJSONArray(0);
    if(box==null||box.length()!=4||box.getDouble(3)<=box.getDouble(1)){rows.add(null);continue;}
    rows.add(new Row(b.getString("text"),box.getDouble(0),box.getDouble(1),box.getDouble(2),box.getDouble(3)));
   }
   int[] ids=groups(rows);String group=null;
   for(int i=0;i<ids.length;i++){
    if(ids[i]==0)continue;
    JSONObject b=blocks.getJSONObject(start+i);
    if(i==0||ids[i]!=ids[i-1])group=b.getString("block_id");
    b.put("recognized_role",ids[i]<0?"heading":"body").put("recognized_paragraph",group).put("original_page",page);
   }
   start+=rows.size();
  }
 }
}
