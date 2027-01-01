package com.creator.RetailFlow.demo.config;

import com.creator.RetailFlow.demo.security.DemoWriteInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class DemoWebConfig implements WebMvcConfigurer {

    private final DemoWriteInterceptor demoWriteInterceptor;

    public DemoWebConfig(DemoWriteInterceptor demoWriteInterceptor) {
        this.demoWriteInterceptor = demoWriteInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(demoWriteInterceptor)
                .addPathPatterns("/api/**");
    }
}
