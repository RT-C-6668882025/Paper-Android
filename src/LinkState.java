package studio.paper.workspace;

final class LinkState {
    static String label(boolean paired,String state,long age){
        if(!paired)return "未配对";
        switch(state){
            case "revoked":return "配对已失效";
            case "working":return "AI 正在操作";
            case "connecting":return "正在连接";
            case "ready":if(age>=0 && age<20000)return "已就绪";
            default:return "重连中";
        }
    }
}
