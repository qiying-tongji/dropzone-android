// 合成单条件查询，比较检索通道开关。只复用排名、融合和动态筛选，不模拟模型理解或最终回答。
import com.bitocean.dropzone.ai.*;
import java.util.*;
import java.io.*;

class RouteBench {
    static final float[] QUERY={1,0};
    static final String[] MODES={"fields","fields+desc","fields+vectors","all","no_image","no_text","concat"};
    static IndexedVector row(long id,String mode,double score){
        return new IndexedVector(id,mode,"1","",new float[]{(float)score,(float)Math.sqrt(1-score*score)});
    }
    static List<Long> top(String mode, List<Long> field,List<Long> desc,Map<Long,Double> image,Map<Long,Double> text){
        if(mode.equals("fields")) return field.stream().limit(5).toList();
        if(mode.equals("fields+vectors")) desc=List.of();
        if(mode.equals("no_image") || mode.equals("fields+desc")) image=Map.of();
        if(mode.equals("no_text") || mode.equals("fields+desc")) text=Map.of();
        var routes=List.of(field,desc,List.copyOf(image.keySet()),List.copyOf(text.keySet()));
        int limit=AiSearchConfig.RrfLimit;
        var pool=mode.equals("concat") ? routes.stream().flatMap(List::stream).distinct().limit(limit).toList()
                : VectorMath.INSTANCE.fuse(routes,limit,AiSearchConfig.RrfK);
        var items=new ArrayList<ScoredCandidate>();
        for(long id:pool){
            double score=field.contains(id)||desc.contains(id)?1:Math.max(image.getOrDefault(id,0.),text.getOrDefault(id,0.));
            items.add(new ScoredCandidate(id,score,"",score));
        }
        var result=new LinkedHashSet<>(field);
        result.addAll(CandidatePolicy.INSTANCE.select(items,CandidatePolicy.MaxCandidates));
        return result.stream().limit(5).toList();
    }
    public static void main(String[] args) throws Exception {
        Random r=new Random(20261219);
        try(PrintWriter out=new PrintWriter("10-routes.csv")){
            out.println("query,mode,target,top5,rank");
            for(int i=0;i<200;i++){
                long target=r.nextInt(200);
                var field=new ArrayList<Long>();
                var desc=new ArrayList<Long>();
                var rows=new ArrayList<IndexedVector>();
                for(long id=0;id<200;id++){
                    boolean match=id==target;
                    if(r.nextDouble()<(match?.35:.003)) field.add(id);
                    if(r.nextDouble()<(match?.40:.005)) desc.add(id);
                    for(String channel:List.of("image","text")){
                        double score=match?.55+.44*r.nextDouble():.25+.62*r.nextDouble();
                        rows.add(row(id,channel,score));
                    }
                }
                var image=SemanticRanking.INSTANCE.rank(rows,QUERY,"image");
                var text=SemanticRanking.INSTANCE.rank(rows,QUERY,"text");
                for(String mode:MODES){
                    var ids=top(mode,field,desc,image,text);
                    out.println(i+","+mode+","+target+","+ids.toString().replace(",",";")+","+(ids.indexOf(target)+1));
                }
            }
        }
    }
}
