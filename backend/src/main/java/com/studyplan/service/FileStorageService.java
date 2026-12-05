package com.studyplan.service;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.studyplan.common.BizException;
import com.studyplan.config.AppProperties;

/**
 * 本地磁盘存储（上云后可换对象存储）。存储键形如 wrong/{用户ID}/{yyyyMM}/{随机名}.jpg，
 * 只保存在 file_record.url，不直接给前端；前端经 /api/files/{id} 鉴权后读取（UC-S-05 业务规则、S5）。
 */
@Service
public class FileStorageService {

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final Path root;
    private final Clock clock;

    public FileStorageService(AppProperties props, Clock clock) {
        this.root = Path.of(props.getUpload().getDir()).toAbsolutePath().normalize();
        this.clock = clock;
    }

    public String save(Long ownerId, byte[] bytes, String ext) {
        return save("wrong", ownerId, bytes, ext);
    }

    String saveQuestionImage(Long clazzId, byte[] bytes, ImageType type) {
        return save("question", clazzId, bytes, type.ext);
    }

    private String save(String directory, Long ownerId, byte[] bytes, String ext) {
        String key = directory + "/" + ownerId + "/" + LocalDate.now(clock).format(MONTH) + "/"
                + UUID.randomUUID().toString().replace("-", "") + "." + ext;
        Path target = resolve(key);
        boolean created = false;
        try {
            Files.createDirectories(target.getParent());
            try (OutputStream stream = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW)) {
                created = true;
                stream.write(bytes);
            }
        } catch (IOException e) {
            if (created) {
                deleteQuietly(key);
            }
            throw new IllegalStateException("保存图片失败", e);
        }
        return key;
    }

    /** 按指定的存储路径写入（演示图片还原用）；已存在时不覆盖，返回是否写入 */
    public boolean saveIfAbsent(String key, byte[] bytes) {
        Path target = resolve(key);
        if (Files.exists(target)) {
            return false;
        }
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, bytes, StandardOpenOption.CREATE_NEW);
            return true;
        } catch (IOException e) {
            throw new IllegalStateException("保存图片失败", e);
        }
    }

    public byte[] read(String key) throws IOException {
        return Files.readAllBytes(resolve(key));
    }

    public boolean exists(String key) {
        return Files.isRegularFile(resolve(key));
    }

    public void deleteQuietly(String key) {
        try {
            Files.deleteIfExists(resolve(key));
        } catch (IOException | RuntimeException ignored) {
            // 清理失败不影响主流程
        }
    }

    /** 防路径穿越：解析后必须仍在上传根目录内 */
    private Path resolve(String key) {
        Path p = root.resolve(key.replaceFirst("^[/\\\\]+", "")).normalize();
        if (!p.startsWith(root)) {
            throw BizException.forbidden();
        }
        return p;
    }

    /** 按文件头判断真实类型，不信任文件名与 Content-Type；不是 jpg/png/webp 返回 null */
    public static ImageType detect(byte[] b) {
        if (b.length >= 3 && (b[0] & 0xff) == 0xFF && (b[1] & 0xff) == 0xD8 && (b[2] & 0xff) == 0xFF) {
            return ImageType.JPG;
        }
        if (b.length >= 8 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G'
                && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A) {
            return ImageType.PNG;
        }
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return ImageType.WEBP;
        }
        return null;
    }

    public enum ImageType {
        JPG("jpg", "image/jpeg"), PNG("png", "image/png"), WEBP("webp", "image/webp");

        public final String ext;
        public final String mime;

        ImageType(String ext, String mime) {
            this.ext = ext;
            this.mime = mime;
        }
    }
}
