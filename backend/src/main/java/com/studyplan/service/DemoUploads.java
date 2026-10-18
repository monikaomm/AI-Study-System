package com.studyplan.service;

import java.io.IOException;
import java.io.InputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.studyplan.entity.FileRecord;
import com.studyplan.mapper.FileRecordMapper;

/**
 * 演示数据（sql/seed.sql）里的错题原图：图片随后端一起打包在 classpath:demo-uploads/ 下，
 * 启动时只在"有 file_record 指向它、而上传目录里还没有这个文件"时复制过去，已有的文件不覆盖。
 * 这样本机、Docker、云服务器导入演示数据后，原图都能正常显示；没导入演示数据时什么也不做。
 */
@Component
public class DemoUploads implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoUploads.class);
    static final String PREFIX = "demo-uploads/";

    private final FileRecordMapper fileMapper;
    private final FileStorageService storage;

    public DemoUploads(FileRecordMapper fileMapper, FileStorageService storage) {
        this.fileMapper = fileMapper;
        this.storage = storage;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            restore();
        } catch (RuntimeException | IOException e) {
            log.warn("还原演示图片失败（不影响启动）：{}", e.getMessage());
        }
    }

    /** 返回本次复制的文件数 */
    public int restore() throws IOException {
        int copied = 0;
        Resource[] assets = new PathMatchingResourcePatternResolver().getResources("classpath*:" + PREFIX + "**/*.*");
        for (Resource r : assets) {
            String full = r.getURL().toString();
            int i = full.indexOf(PREFIX);
            if (i < 0) {
                continue;
            }
            String key = "/" + full.substring(i + PREFIX.length());
            boolean referenced = fileMapper.selectCount(new LambdaQueryWrapper<FileRecord>().eq(FileRecord::getUrl, key)) > 0;
            if (!referenced || storage.exists(key)) {
                continue;
            }
            try (InputStream in = r.getInputStream()) {
                if (storage.saveIfAbsent(key, in.readAllBytes())) {
                    copied++;
                }
            }
        }
        if (copied > 0) {
            log.info("已还原 {} 张演示错题原图到上传目录", copied);
        }
        return copied;
    }
}
