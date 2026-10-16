package com.studyplan.service.sms;

/** 短信下发接口。冲刺阶段用 MockSmsSender（打印到日志），上云后换成真实短信服务实现即可。 */
public interface SmsSender {
    void send(String phone, String code, String scene);
}
