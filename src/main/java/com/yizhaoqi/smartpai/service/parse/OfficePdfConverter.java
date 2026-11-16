package com.yizhaoqi.smartpai.service.parse;
import java.nio.file.*;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
/** Shared isolated conversion; both indexing and attachment billing submit these exact PDF pages. */
public final class OfficePdfConverter {
    private OfficePdfConverter() {}
    public static Path convert(Path file,Path dir,String command) throws Exception {
        Path output=dir.resolve("source.pdf");
        Path profile = Files.createDirectory(dir.resolve("office-profile"));
        // 独立 profile，禁止宏与自动更新链接，不接管用户正在打开的 Office 进程。
        Files.createDirectories(profile.resolve("user"));
        Files.writeString(profile.resolve("user/registrymodifications.xcu"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <oor:items xmlns:oor="http://openoffice.org/2001/registry">
                <item oor:path="/org.openoffice.Office.Common/Security/Scripting"><prop oor:name="MacroSecurityLevel" oor:op="fuse"><value>3</value></prop></item>
                <item oor:path="/org.openoffice.Office.Common/Load"><prop oor:name="UpdateMode" oor:op="fuse"><value>0</value></prop></item>
                </oor:items>
                """);
        Process process = new ProcessBuilder(command, "-env:UserInstallation=" + profile.toUri(),
                "--headless", "--norestore", "--convert-to", "pdf", "--outdir", dir.toString(), file.toString())
                .redirectErrorStream(true).redirectOutput(dir.resolve("office.log").toFile()).start();
        try {
            if (!process.waitFor(120, TimeUnit.SECONDS)) throw new IOException("Office 转换超时，请转为 PDF 后上传");
            if (process.exitValue() != 0 || !Files.isRegularFile(output)) throw new IOException("Office 转换失败，请检查 LibreOffice 或转为 PDF 上传");
            return output;
        } finally {
            if (process.isAlive()) { process.destroy(); if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroyForcibly(); }
        }
    }
}
