package com.haoclass.common.feign;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 读取内部密钥
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "haoclass.security")
public class CommonSecurityProperties {

    private String internalSecret = "haoclass-internal-request-secret-change-me";

}
