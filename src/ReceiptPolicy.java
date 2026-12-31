package studio.paper.workspace;

final class ReceiptPolicy {
    static boolean oversized(int bytes){return bytes>1024*1024;}
    static boolean rejected(int status){return status==400||status==413||status==404;}
}
