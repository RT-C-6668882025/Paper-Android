package studio.paper.workspace;

import android.graphics.Bitmap;
import android.graphics.RectF;
import java.util.*;
import org.opencv.android.OpenCVLoader;
import org.opencv.android.Utils;
import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;

/** Own all native buffers for a single operation. No Mat survives the page. */
final class PaperVision implements AutoCloseable {
 private final List<Mat> buffers=new ArrayList<>();
 private <T extends Mat> T own(T m){buffers.add(m);return m;}
 private Mat mat(){return own(new Mat());}
 private static volatile boolean loaded;
 static synchronized void init(){
  if(!loaded)loaded=OpenCVLoader.initLocal();
  if(!loaded)throw new IllegalStateException("OpenCV unavailable");
 }
 // PDFBox sorts by baseline. Use OpenCV projection segmentation for untagged
 // parallel text flows. A spanning line remains in the engine's original position.
 static Map<String,Integer> columns(List<PaperRecognition.Word> words){
  Map<String,Integer> result=new HashMap<>();
  if(words.isEmpty()||!words.get(0).sourceLine.startsWith("pdf:"))return result;
  init();
  final int n=1024;
  Mat mask=Mat.zeros(n,n,CvType.CV_8UC1),projection=new Mat(),profile=new Mat(),labels=new Mat(),kernel=new Mat();
  try{
   List<Float> heights=new ArrayList<>();
   for(PaperRecognition.Word w:words)if(w.sourceLine.startsWith("pdf:")){
    RectF b=w.rect;heights.add(b.height());
    Imgproc.rectangle(mask,new Point(b.left*n,b.top*n),new Point(b.right*n,b.bottom*n),new Scalar(255),-1);
   }
   Collections.sort(heights);
   Core.reduce(mask,projection,0,Core.REDUCE_SUM,CvType.CV_32F);
   Core.normalize(projection,profile,0,255,Core.NORM_MINMAX,CvType.CV_8U);
   Imgproc.threshold(profile,profile,0,255,Imgproc.THRESH_BINARY|Imgproc.THRESH_OTSU);
   int span=Math.max(1,Math.round(heights.get(heights.size()/2)*n))|1;
   kernel.create(1,span,CvType.CV_8U);kernel.setTo(new Scalar(1));
   Imgproc.morphologyEx(profile,profile,Imgproc.MORPH_CLOSE,kernel);
   int count=Imgproc.connectedComponents(profile,labels)-1;
   if(count<2)return result;
   int[] ids=new int[n];labels.get(0,0,ids);
   Map<String,Set<Integer>> byLine=new HashMap<>();
   for(PaperRecognition.Word w:words){
    if(!w.sourceLine.startsWith("pdf:"))continue;
    int id=ids[Math.min(n-1,Math.max(0,(int)(n*w.rect.centerX())))];

    result.put(w.id,id);
    byLine.computeIfAbsent(w.sourceLine,k->new HashSet<>()).add(id);
   }
   for(PaperRecognition.Word w:words){
    Set<Integer> line=byLine.get(w.sourceLine);
    if(line!=null&&line.contains(0))result.put(w.id,0);
   }
   // Only group columns if PDFBox actually placed parallel runs on shared lines.
   if(byLine.values().stream().filter(v->!v.contains(0)&&v.size()==count).count()<2)return Collections.emptyMap();
   return result;
  }finally{mask.release();projection.release();profile.release();labels.release();kernel.release();}
 }
 final Mat gray;
 PaperVision(Bitmap bitmap){
  init();
  try{
   Mat rgba=mat();Utils.bitmapToMat(bitmap,rgba);
   gray=mat();Imgproc.cvtColor(rgba,gray,Imgproc.COLOR_RGBA2GRAY);
   rgba.release();
  }catch(RuntimeException|Error e){close();throw e;}
 }
 public void close(){for(Mat m:buffers)m.release();buffers.clear();}
 private Mat kernel(int w,int h){return own(Imgproc.getStructuringElement(Imgproc.MORPH_RECT,new Size(w,h)));}
 Bitmap normalize(){
  Mat bg=mat(),corrected=mat();
  Imgproc.morphologyEx(gray,bg,Imgproc.MORPH_CLOSE,kernel(31,31));
  Imgproc.GaussianBlur(bg,bg,new Size(15,15),0);
  Core.divide(gray,bg,corrected,255.0);
  Bitmap result=Bitmap.createBitmap(gray.cols(),gray.rows(),Bitmap.Config.ARGB_8888);
  Utils.matToBitmap(corrected,result);return result;
 }
 private List<MatOfPoint> contours(Mat mask,Mat hierarchy,int mode){
  List<MatOfPoint> all=new ArrayList<>();
  try{Imgproc.findContours(mask,all,hierarchy,mode,Imgproc.CHAIN_APPROX_SIMPLE);return all;}
  finally{buffers.addAll(all);}
 }
 float[] quad(){
  Mat mask=mat();
  Imgproc.GaussianBlur(gray,mask,new Size(5,5),0);
  Imgproc.threshold(mask,mask,0,255,Imgproc.THRESH_BINARY|Imgproc.THRESH_OTSU);
  List<MatOfPoint> all=contours(mask,mat(),Imgproc.RETR_EXTERNAL);
  if(all.isEmpty())return null;
  MatOfPoint largest=Collections.max(all,Comparator.comparingDouble(c->Imgproc.contourArea(c)));
  // The frame is not an observed page edge. A shadow often splits a full
  // frame into two rectangles; perspective correction would discard text.
  Rect bounds=Imgproc.boundingRect(largest);
  if(bounds.x==0||bounds.y==0||bounds.x+bounds.width>=gray.cols()||
      bounds.y+bounds.height>=gray.rows())return null;
  MatOfPoint2f shape=own(new MatOfPoint2f(largest.toArray())),poly=own(new MatOfPoint2f());
  Imgproc.approxPolyDP(shape,poly,Imgproc.arcLength(shape,true)*.02,true);
  Point[] pts=poly.toArray();
  if(pts.length!=4)return null;
  int start=0;
  for(int i=1;i<4;i++)if(pts[i].x+pts[i].y<pts[start].x+pts[start].y)start=i;
  int step=Imgproc.contourArea(poly,true)>0?1:-1;
  float[] q=new float[8];
  for(int i=0;i<4;i++){
   Point p=pts[(start+4+i*step)%4];
   q[2*i]=(float)p.x/gray.cols();q[2*i+1]=(float)p.y/gray.rows();
  }
  return PaperImage.valid(q)?q:null;
 }
 // OpenCV morph_lines extraction. Each enclosed hole is a candidate cell.
 List<PaperLayout.Table> grids(int rotation,List<PaperRecognition.Word> words,List<String> warnings){
  int w=gray.cols(),h=gray.rows();
  Mat ink=mat(),horizontal=mat(),vertical=mat(),grid=mat(),hierarchy=mat();
  Imgproc.adaptiveThreshold(gray,ink,255,Imgproc.ADAPTIVE_THRESH_MEAN_C,Imgproc.THRESH_BINARY_INV,15,2);
  Imgproc.morphologyEx(ink,horizontal,Imgproc.MORPH_OPEN,kernel(Math.max(15,w/30),1));
  Imgproc.morphologyEx(ink,vertical,Imgproc.MORPH_OPEN,kernel(1,Math.max(15,h/30)));
  Core.bitwise_or(horizontal,vertical,grid);
  Imgproc.morphologyEx(grid,grid,Imgproc.MORPH_CLOSE,kernel(3,3));
  List<MatOfPoint> all=contours(grid,hierarchy,Imgproc.RETR_CCOMP);
  Map<Integer,List<RectF>> groups=new LinkedHashMap<>();
  for(int i=0;i<all.size();i++){
   int parent=(int)hierarchy.get(0,i)[3];if(parent<0)continue;
   Rect r=Imgproc.boundingRect(all.get(i));
   if(r.width<8||r.height<8)continue;
   RectF box=new RectF((float)r.x/w,(float)r.y/h,(float)(r.x+r.width)/w,(float)(r.y+r.height)/h);
   groups.computeIfAbsent(parent,k->new ArrayList<>()).add(PaperRecognition.toCanonical(box,rotation));
  }
  List<PaperLayout.Table> result=new ArrayList<>();
  for(List<RectF> boxes:groups.values()){
   if(boxes.size()<2)continue;
   PaperLayout.Table table=assemble(boxes,words);
   if(table!=null)result.add(table);
   else warnings.add("表格存在合并或断线，保留原图供核对");
  }
  return result;
 }
 // Accept only a complete Cartesian product of row and column intervals.
 private static PaperLayout.Table assemble(List<RectF> boxes,List<PaperRecognition.Word> words){
  TreeSet<Float> xs=new TreeSet<>(),ys=new TreeSet<>();
  RectF bounds=new RectF(boxes.get(0));
  for(RectF b:boxes){xs.add(b.left);ys.add(b.top);bounds.union(b);}
  int rows=ys.size(),cols=xs.size();
  if(rows<2||cols<2||(long)rows*cols!=boxes.size())return null;
  boxes.sort(Comparator.comparingDouble((RectF b)->b.top).thenComparingDouble(b->b.left));
  List<PaperLayout.Cell> cells=new ArrayList<>();
  List<Float> x=new ArrayList<>(xs),y=new ArrayList<>(ys);
  for(int i=0;i<boxes.size();i++){
   RectF b=boxes.get(i);int row=i/cols,col=i%cols;
   if(b.left!=x.get(col)||b.top!=y.get(row)||b.right!=boxes.get(col).right||b.bottom!=boxes.get(row*cols).bottom)return null;
   List<PaperRecognition.Word> inside=new ArrayList<>();
   for(PaperRecognition.Word word:words)if(b.contains(word.rect.centerX(),word.rect.centerY()))inside.add(word);
   cells.add(new PaperLayout.Cell(row,col,b,inside));
  }
  return new PaperLayout.Table(bounds,rows,cols,cells);
 }
}
