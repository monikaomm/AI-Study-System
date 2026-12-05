package com.studyplan.service;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import com.studyplan.common.BizException;
import com.studyplan.config.AppProperties;
import com.studyplan.entity.Clazz;
import com.studyplan.entity.Question;
import com.studyplan.mapper.ClazzMapper;
import com.studyplan.mapper.PaperQuestionMapper;
import com.studyplan.mapper.QuestionMapper;
import com.studyplan.security.UserContext.CurrentUser;
import com.studyplan.service.FileStorageService.ImageType;

@Service
public class QuestionImageService {

    public static final String PATH = "/api/question-images";
    private static final Pattern STORAGE_KEY = Pattern.compile("question/[0-9]+/[0-9]{6}/[0-9a-f]{32}\\.(jpg|png|webp)");

    private final FileStorageService storage;
    private final QuestionMapper questionMapper;
    private final ClazzMapper clazzMapper;
    private final PaperQuestionMapper paperQuestions;
    private final AppProperties.Upload upload;
    private final Clock clock;

    public QuestionImageService(FileStorageService storage, QuestionMapper questionMapper, ClazzMapper clazzMapper,
                                PaperQuestionMapper paperQuestions, AppProperties props, Clock clock) {
        this.storage = storage;
        this.questionMapper = questionMapper;
        this.clazzMapper = clazzMapper;
        this.paperQuestions = paperQuestions;
        this.upload = props.getUpload();
        this.clock = clock;
    }

    public record Image(byte[] bytes, ImageType type) {
    }

    /** 题库与试卷只返回鉴权地址。 */
    public static String imageUrl(Question question) {
        return hasImageKey(question) ? PATH + "/" + question.getId() : null;
    }

    private static boolean hasImageKey(Question question) {
        return question != null && question.getClazzId() != null && question.getImageUrl() != null
                && question.getImageUrl().startsWith("question/" + question.getClazzId() + "/")
                && STORAGE_KEY.matcher(question.getImageUrl()).matches();
    }

    /** 和批量入库共用事务；回滚时清除已写到磁盘的配图。 */
    String save(Long clazzId, MultipartFile file) {
        if (file.isEmpty()) {
            throw BizException.badRequest("题目配图不能为空");
        }
        if (file.getSize() > upload.getMaxFileBytes()) {
            throw BizException.badRequest("单张图片不能超过 " + (upload.getMaxFileBytes() / 1024 / 1024) + " MB");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw BizException.badRequest("图片读取失败，请重试");
        }
        ImageType type = FileStorageService.detect(bytes);
        if (type == null) {
            throw BizException.badRequest("只支持 jpg / png / webp 图片");
        }
        String key = storage.saveQuestionImage(clazzId, bytes, type);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    storage.deleteQuietly(key);
                }
            }
        });
        return key;
    }

    public Image read(CurrentUser user, Long questionId) {
        Question question = questionMapper.selectById(questionId);
        if (!hasImageKey(question) || !canRead(user, question)) {
            throw BizException.forbidden();
        }
        try {
            byte[] bytes = storage.read(question.getImageUrl());
            ImageType type = FileStorageService.detect(bytes);
            if (type != null) {
                return new Image(bytes, type);
            }
        } catch (IOException e) {
            throw new BizException(HttpStatus.NOT_FOUND, "FILE_MISSING", "题目配图已丢失");
        }
        throw new BizException(HttpStatus.NOT_FOUND, "FILE_MISSING", "题目配图已丢失");
    }

    private boolean canRead(CurrentUser user, Question question) {
        return switch (user.role()) {
            case TEACHER -> ownsQuestion(user.id(), question) || paperQuestions.inTeacherPaper(user.id(), question.getId());
            case STUDENT -> paperQuestions.inStudentPaper(user.id(), question.getId(), LocalDateTime.now(clock));
            default -> false;
        };
    }

    private boolean ownsQuestion(Long teacherId, Question question) {
        if (question.getDeletedAt() != null) {
            return false;
        }
        Clazz clazz = clazzMapper.selectById(question.getClazzId());
        return clazz != null && clazz.getDeletedAt() == null && teacherId.equals(clazz.getTeacherId());
    }
}
