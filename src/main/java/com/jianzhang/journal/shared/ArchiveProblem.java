package com.jianzhang.journal.shared;

public class ArchiveProblem extends RuntimeException {
    private final int status;
    public ArchiveProblem(int status,String message){super(message);this.status=status;}
    public int status(){return status;}
    public static ArchiveProblem missing(){return new ArchiveProblem(404,"这一页不存在，或不属于当前账号。");}
    public static ArchiveProblem conflict(){return new ArchiveProblem(409,"这条记录已在别处更新或移入回收站。你的文字仍保留在这里，请复制草稿后重新打开最新版本。");}
}
