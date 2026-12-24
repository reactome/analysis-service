package org.reactome.server.analysis.service.config;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.reactome.server.analysis.core.data.AnalysisData;
import org.reactome.server.analysis.core.result.utils.ExternalAnalysisResultCheck;
import org.reactome.server.analysis.core.result.utils.TokenUtils;
import org.reactome.server.analysis.service.handler.FileDeletorScheduler;
import org.reactome.server.analysis.service.handler.HandlerExceptionResolverImpl;
import org.reactome.server.analysis.service.helper.AnalysisHelper;
import org.reactome.server.analysis.service.helper.FileCheckerController;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.PropertySource;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.multipart.commons.CommonsMultipartResolver;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;
import java.util.Locale;

// adding this property source to fix problems when application starts and it could not resolve placeholder 'spring.neo4j.uri' in value "${spring.neo4j.uri}"
@PropertySource("classpath:application.properties")
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${analysis.data.file}")
    String fileName;

    @Value("${analysis.data.tmp}")
    String analysisDataTmpPath;

    /**
     * The service runs with an English default locale: identifiers are upper-cased, and the
     * parser's messages and the tokens' dates are formatted, with the default locale. The PDF
     * report's library set it when it was created at startup; this keeps it now that the report
     * is gone.
     */
    public WebConfig() {
        Locale.setDefault(Locale.ENGLISH);
    }

    @Override
    public void configureMessageConverters(List<HttpMessageConverter<?>> converters) {
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
        MappingJackson2HttpMessageConverter mappingJackson2HttpMessageConverter = new MappingJackson2HttpMessageConverter(objectMapper);
        converters.add(mappingJackson2HttpMessageConverter);
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/**").addResourceLocations("/resources/");

        registry.addResourceHandler("swagger-ui.html")
                .addResourceLocations("classpath:/META-INF/resources/");
        registry.addResourceHandler("/webjars/**")
                .addResourceLocations("classpath:/META-INF/resources/webjars/");
    }

    @Bean
    public CommonsMultipartResolver multipartResolver() {
        CommonsMultipartResolver multipartResolver = new CommonsMultipartResolver();
        multipartResolver.setMaxUploadSize(52428800); //10 MB  // 52428800 = 50 MB // 209715200 = 200MB
        return multipartResolver;
    }

    @Bean
    public HandlerExceptionResolverImpl handlerExceptionResolver() {
        return new HandlerExceptionResolverImpl();
    }

    @Bean(destroyMethod = "interrupt")
    public AnalysisData analysisData() {
        AnalysisData analysisData = new AnalysisData();
        analysisData.setFileName(fileName);
        return analysisData;
    }

    @Bean
    public AnalysisHelper analysisHelper() {
        return new AnalysisHelper();
    }

    @Bean
    public ExternalAnalysisResultCheck externalAnalysisResultCheck() {
        return new ExternalAnalysisResultCheck();
    }

    @Bean(destroyMethod = "interrupt", name = "FileCheckerController")
    public FileCheckerController fileCheckerController() {
        FileCheckerController fileCheckerController = new FileCheckerController();
        fileCheckerController.setPathDirectory(analysisDataTmpPath);
        fileCheckerController.setMaxSize(2684354560L); // 2684354560 = 2.5GB // 5368709120 = 5 GB // 10737418240 = 10GB
        fileCheckerController.setThreshold(524288000L); //10485760 = 10MB // 524288000 = 500MB // 1073741824 = 1GB
        fileCheckerController.setTime(10000L); // 10 sec
        fileCheckerController.setTtl(604800000L); // 1 week (SAB suggestion)
        return fileCheckerController;
    }

    @Bean
    public TokenUtils tokenUtils() {
        TokenUtils tokenUtils = new TokenUtils();
        tokenUtils.setPathDirectory(analysisDataTmpPath);
        return tokenUtils;
    }

    @Bean
    public FileDeletorScheduler fileDeletorScheduler() {
        return new FileDeletorScheduler();
    }
}
