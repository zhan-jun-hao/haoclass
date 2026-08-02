package com.haoclass.main;

import com.haoclass.common.feign.InternalFeignConfiguration;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;

// 所有 Feign 客户端默认使用 InternalFeignConfiguration 这个配置
@EnableFeignClients(
        basePackages = {"com.haoclass.coupon.api.client", "com.haoclass.pay.api.client"},
        defaultConfiguration = InternalFeignConfiguration.class)
@EnableScheduling
@SpringBootApplication(scanBasePackages = {
        "com.haoclass.main",
        "com.haoclass.common"
})
@MapperScan("com.haoclass.main.infrastructure.persistence.mapper")
public class MainServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(MainServiceApplication.class, args);
    }
}
