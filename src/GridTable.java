package studio.paper.workspace;
import java.io.*;
import java.util.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import static studio.paper.workspace.PaperEditor.Renderer.*;

/** Paginate a logical grid. Each page clips merged cell borders to its own fragment. */
final class GridTable{
 static final class Cell{
  int row,col,rs,cs;boolean title;String text;List<String> lines;
 }
 static int span(Element e,String name,int max){
  try{return Math.max(1,Math.min(max,Integer.parseInt(e.attr(name))));}catch(Exception ex){return 1;}
 }
 static boolean draw(Typeset t,String html)throws IOException{
  Element table=Jsoup.parseBodyFragment(html).selectFirst("table");
  if(table==null||table.select("table").size()>1)return false;
  List<Element> rows=table.select("tr");int n=rows.size();if(n==0||n>1000)return false;
  List<Cell> cells=new ArrayList<>();boolean[][] used=new boolean[n][16];int cols=0;
  for(int i=0;i<n;i++){
   int col=0;
   for(Element e:rows.get(i).children()){
    if(!e.normalName().equals("td")&&!e.normalName().equals("th"))continue;
    while(col<16&&used[i][col])col++;
    Cell c=new Cell();c.row=i;c.col=col;c.rs=span(e,"rowspan",n-i);c.cs=span(e,"colspan",16);
    if(col+c.cs>16)return false;
    for(int y=i;y<i+c.rs;y++)for(int x=col;x<col+c.cs;x++){if(used[y][x])return false;used[y][x]=true;}
    c.title=e.normalName().equals("th");c.text=e.text();cells.add(c);col+=c.cs;cols=Math.max(cols,col);
   }
  }
  if(cols==0)return false;
  PaperEditor.Renderer r=t.r;float w=(float)INNER/cols;int[] heights=new int[n];Arrays.fill(heights,1);
  for(Cell c:cells){
   c.lines=r.wrap(c.text,w*c.cs-10,11);
   int have=0;for(int k=c.row;k<c.row+c.rs;k++)have+=heights[k];
   if(c.lines.size()>have)heights[c.row+c.rs-1]+=c.lines.size()-have;
  }
  int[] y=new int[n+1];for(int i=0;i<n;i++)y[i+1]=y[i]+heights[i];
  for(int start=0;start<y[n];){
   t.keep(23);int end=Math.min(y[n],start+(int)((HEIGHT-MARGIN-r.y)/23));
   if(end<y[n])for(int j=n;j>0;j--)if(y[j]<=end&&y[j]>start){end=y[j];break;}
   for(Cell c:cells){
    int first=Math.max(start,y[c.row]),last=Math.min(end,y[c.row+c.rs]);if(last<=first)continue;
    float x=MARGIN+c.col*w,top=r.y+23*(first-start),h=(last-first)*23;
    r.stream.addRect(x,HEIGHT-top-h,w*c.cs,h);r.stream.setStrokingColor(194,194,189);r.stream.setLineWidth(.6f);
    if(c.title){r.stream.setNonStrokingColor(238,237,232);r.stream.fillAndStroke();}else r.stream.stroke();
    for(int i=first;i<last&&i-y[c.row]<c.lines.size();i++)r.line(c.lines.get(i-y[c.row]),x+5,top+5+23*(i-first),11);
   }
   r.mark(MARGIN,r.y,WIDTH-MARGIN,r.y+(end-start)*23,"grid:"+start+":"+end+":"+html.hashCode());r.y+=(end-start)*23;start=end;
   if(start<y[n])r.next();
  }
  r.y+=6;return true;
 }
}
