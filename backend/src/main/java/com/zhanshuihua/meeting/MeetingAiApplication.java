package com.zhanshuihua.meeting;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.web.servlet.ServletComponentScan;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableAsync
@ServletComponentScan
@MapperScan("com.zhanshuihua.meeting.**.mapper")
public class MeetingAiApplication {

    public static void main(String[] args) {
        SpringApplication.run(MeetingAiApplication.class, args);
    }
}
