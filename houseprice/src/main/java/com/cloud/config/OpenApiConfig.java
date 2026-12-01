package com.cloud.houseprice.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Configuration;

@Configuration
@OpenAPIDefinition(
        info = @Info(
                title = "Cloudfly Cloud Lab API",
                version = "1.0.0",
                description = "Cloudfly学习总结的云端实践 API：房价数据展示、用户认证与真实房价指数"
        )
)
@SecurityScheme(
        name = "SessionCookie",
        type = SecuritySchemeType.APIKEY,
        in = SecuritySchemeIn.COOKIE,
        paramName = "SESSION_ID",
        description = "登录成功后由服务端设置的 HttpOnly Session Cookie"
)
public class OpenApiConfig {
}