package studio.paper.workspace;
import java.util.*;
import org.commonmark.node.*;
import org.commonmark.parser.*;

/** Use CommonMark source positions to keep PDF regions aligned to editable source blocks. */
final class MarkdownCode {
 static final Parser parser=Parser.builder().includeSourceSpans(IncludeSourceSpans.BLOCKS).build();
 static Map<Integer,String> lines(String markdown){
  Map<Integer,String> result=new HashMap<>();
  if(!markdown.contains("```")&&!markdown.contains("~~~"))return result;
  Node root=parser.parse(markdown);
  ArrayDeque<Node> nodes=new ArrayDeque<>();nodes.push(root);
  while(!nodes.isEmpty()){
   Node node=nodes.pop();
   if(node instanceof FencedCodeBlock){
    FencedCodeBlock block=(FencedCodeBlock)node;
    List<SourceSpan> spans=block.getSourceSpans();
    if(spans.isEmpty())continue;
    int start=spans.get(0).getLineIndex();
    String info=block.getInfo();
    result.put(start,info==null||info.isEmpty()?"代码":info);
    String[] lines=block.getLiteral().split("\n",-1);
    for(int i=0;i<lines.length-1;i++)result.put(start+i+1,lines[i]);
    int end=spans.get(spans.size()-1).getLineIndex();
    if(end>=start+lines.length)result.put(end,"");
   }else for(Node child=node.getFirstChild();child!=null;child=child.getNext())nodes.push(child);
  }
  return result;
 }
}
