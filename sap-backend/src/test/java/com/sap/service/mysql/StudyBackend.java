package com.sap.service.mysql;

import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import com.sap.config.MyBatisPlusConfig;
import com.sap.config.MyMetaObjectHandler;
import com.sap.controller.StudyController;
import com.sap.service.*;
import com.sap.service.mail.EmailBusinessHooks;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;

import javax.sql.DataSource;

import static org.mockito.Mockito.mock;

/** 使用主后端的 JPA 升级、MyBatis、事务和学习小组模块，不启动定时任务或外部服务。 */
@TestConfiguration(proxyBeanMethods = false)
@ImportAutoConfiguration({HibernateJpaAutoConfiguration.class, JdbcTemplateAutoConfiguration.class,
        MybatisPlusAutoConfiguration.class, TransactionAutoConfiguration.class})
@EntityScan("com.sap.entity")
@MapperScan("com.sap.mapper")
@Import({MyBatisPlusConfig.class, MyMetaObjectHandler.class, StudyService.class, StudyOjService.class,
        StudyController.class, HomeworkPreviewService.class, CacheService.class})
class StudyBackend {
    static ConfigurableApplicationContext start(DataSource source) {
        return new SpringApplicationBuilder(StudyBackend.class)
                .web(WebApplicationType.NONE)
                .initializers(ctx -> {
                    var beans = ctx.getBeanFactory();
                    beans.registerSingleton("dataSource", source);
                    beans.registerSingleton("emailHooks", mock(EmailBusinessHooks.class));
                    beans.registerSingleton("cosService", mock(CosService.class));
                    beans.registerSingleton("images", mock(HomeworkImageService.class));
                })
                .run("--spring.config.location=classpath:/application.yml", "--spring.profiles.active=test",
                        "--spring.jpa.properties.hibernate.hbm2ddl.halt_on_error=true");
    }
}
