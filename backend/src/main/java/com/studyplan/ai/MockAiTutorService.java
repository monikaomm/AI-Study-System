package com.studyplan.ai;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

/**
 * 大模型的本地 Mock：按题目上下文拼出"读题 → 知识点 → 思路 → 答案 → 小结"的分步讲解，答辩演示效果与真实讲解一致。
 * 为了能演示 / 测试异常分支，按提问内容触发：
 * <ul>
 *   <li>含 #timeout → 一直不返回，由调用方的超时控制判定为超时（E2）</li>
 *   <li>含 #error   → 服务出错（E2）</li>
 * </ul>
 */
@Component
public class MockAiTutorService implements AiTutorService {

    @Override
    public String explain(Prompt p) {
        String ask = p.askText() == null ? "" : p.askText();
        if (ask.contains("#timeout")) {
            try {
                Thread.sleep(60_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            throw new AiUnavailableException("Mock：模拟大模型超时");
        }
        if (ask.contains("#error")) {
            throw new AiUnavailableException("Mock：模拟大模型出错");
        }

        List<String> steps = new ArrayList<>();
        if (p.stem() != null) {
            steps.add("读题：这道题问的是「" + clip(p.stem(), 60) + "」，先圈出已知条件和要求的量。");
        } else {
            steps.add("明确问题：你问的是「" + clip(ask, 60) + "」。");
        }
        if (p.kpName() != null) {
            steps.add("相关知识：这属于「" + p.kpName() + "」" + (p.chapter() != null && !p.chapter().equals(p.kpName())
                    ? "（" + p.chapter() + "）" : "") + "，先回忆它的定义和常用结论。");
        }
        if (p.analysis() != null && !p.analysis().isBlank()) {
            steps.add("解题思路：" + p.analysis().trim());
        } else if (p.stem() != null) {
            steps.add("解题思路：把条件代入相关公式，一步一步化简，每一步都检查符号和计算。");
        } else {
            steps.add("理解方法：先看课本上的例题，自己动手推一遍，再做 2~3 道同类题巩固。");
        }
        if (p.answer() != null && !p.answer().isBlank()) {
            steps.add("答案：" + p.answer().trim() + (p.options() != null && !p.options().isEmpty() ? "（对照选项再确认一次）" : ""));
        }
        steps.add("小结：做错的地方多半在" + (p.kpName() != null ? "「" + p.kpName() + "」的" : "") + "概念或计算细节上，可以把这道题加入复习。");

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < steps.size(); i++) {
            sb.append("第 ").append(i + 1).append(" 步 · ").append(steps.get(i));
            if (i < steps.size() - 1) {
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    private static String clip(String s, int n) {
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > n ? t.substring(0, n) + "…" : t;
    }

    /** 演示用的拍题讲解：不真看图，给一段标准的"讲思路"结构 */
    @Override
    public String explainPhoto(byte[] image, String askText) {
        String extra = askText == null || askText.isBlank() ? "" : "（你补充的是：「" + clip(askText, 40) + "」）";
        return "第 1 步 · 读题：我先把你拍的这道题认一遍，圈出已知条件和要求的量。" + extra + "\n"
                + "第 2 步 · 定位知识：看它考的是哪个知识点，回忆定义和常用公式。\n"
                + "第 3 步 · 思路：按照这个知识点的常规套路，先把条件代进去，再一步步化简。\n"
                + "第 4 步 · 检查：算完回头验证单位、符号和取值范围。\n"
                + "第 5 步 · 小结：这个题型的关键是先认准考点，再动手算。\n"
                + "（演示模式：配置 AI_PROVIDER=compatible 后，这里就是视觉模型对你这张图的真实讲解。）";
    }
}
