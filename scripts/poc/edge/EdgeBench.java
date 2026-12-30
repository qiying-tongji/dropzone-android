// JVM 精确排名对照。每组使用相同的已归一化输入，计时区间不含生成数据和结果核对。
import com.bitocean.dropzone.ai.*;
import java.util.*;
import java.io.*;

class EdgeBench {
    static final int D=768;
    static Map<Long,Double> rank(List<IndexedVector> rows, float[] q, boolean heap) {
        return heap ? SemanticRanking.INSTANCE.rank(rows,q,"image")
                    : SemanticRankingTestKt.fullRanking(rows,q,"image");
    }
    static void run(PrintWriter out, int n, int percent) {
        Random random=new Random(20261219L+n);
        float[] q=new float[D];
        q[0]=1;
        List<IndexedVector> rows=new ArrayList<>(n);
        for(int i=0;i<n;i++){
            float[] x=new float[D];
            double norm=0;
            for(int j=1;j<D;j++) { x[j]=random.nextFloat()-.5f; norm+=x[j]*x[j]; }
            x[0]=(i%100<percent ? .61f : .1f)+random.nextFloat()*.3f;
            double scale=Math.sqrt((1-x[0]*x[0])/norm);
            for(int j=1;j<D;j++) x[j]*=scale;
            rows.add(new IndexedVector(i,"image","1","",x));
        }
        for(int pair=-8;pair<40;pair++){
            boolean first=pair%2==0;
            long start=System.nanoTime();
            var a=rank(rows,q,first);
            long mid=System.nanoTime();
            var b=rank(rows,q,!first);
            long end=System.nanoTime();
            if(!List.copyOf(a.entrySet()).equals(List.copyOf(b.entrySet())))
                throw new AssertionError("排名或分数不一致");
            if(pair>=0) out.printf(Locale.ROOT,"%d,%d,%d,%d,%d,%d%n",n,percent,pair,
                first?end-mid:mid-start,first?mid-start:end-mid,a.size());
        }
        out.flush();
    }
    public static void main(String[] args) throws Exception {
        try(PrintWriter out=new PrintWriter("11-pairs.csv")){
            out.println("n,pass_pct,pair,full_ns,topk_ns,rows");
            for(int n:new int[]{1000,5000,10000,50000})
                for(int p:new int[]{1,80}) run(out,n,p);
        }
    }
}
