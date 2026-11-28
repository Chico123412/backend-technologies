package com.autoservice.config;

import com.autoservice.batch.*;
import com.autoservice.repository.ServiceRepository;
import jakarta.validation.Validator;
import org.springframework.batch.core.*;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.file.FlatFileItemReader;
import org.springframework.batch.item.file.FlatFileParseException;
import org.springframework.batch.item.file.builder.FlatFileItemReaderBuilder;
import org.springframework.batch.item.file.transform.DelimitedLineTokenizer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.FileSystemResource;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
@EnableConfigurationProperties(ImportSettings.class)
public class CatalogImportConfig {
    @Bean
    @StepScope
    FlatFileItemReader<CatalogRow> catalogReader(@Value("#{jobParameters['file']}") String file) {
        var tokenizer = new DelimitedLineTokenizer();
        tokenizer.setNames("code", "name", "description", "price", "durationMinutes");
        return new FlatFileItemReaderBuilder<CatalogRow>().name("catalogReader")
                .resource(new FileSystemResource(file)).encoding("UTF-8").linesToSkip(1)
                .skippedLinesCallback(header -> {
                    if (!header.equals("code,name,description,price,durationMinutes"))
                        throw new IllegalArgumentException("Некоректний заголовок CSV");
                })
                .lineMapper((line, number) -> {
                    var fields = tokenizer.tokenize(line);
                    return new CatalogRow(number, fields.readString(0).trim(), fields.readString(1).trim(),
                            fields.readString(2).trim(), fields.readString(3).trim(), fields.readString(4).trim());
                }).build();
    }

    @Bean
    @StepScope
    CatalogRowProcessor catalogProcessor(ServiceRepository repository, Validator validator,
            @Value("#{jobParameters['originalFile']}") String originalFile) {
        return new CatalogRowProcessor(repository, validator, originalFile);
    }

    @Bean
    Step catalogImportStep(JobRepository jobs, PlatformTransactionManager transactions, ImportSettings settings,
            FlatFileItemReader<CatalogRow> catalogReader, CatalogRowProcessor catalogProcessor,
            CatalogImportWriter writer, ImportSkipLog skips) {
        return new StepBuilder("catalogImportStep", jobs).<CatalogRow, ImportItem>chunk(settings.chunkSize(), transactions)
                .reader(catalogReader).processor(catalogProcessor).writer(writer)
                .faultTolerant().skipLimit(settings.skipLimit()).skip(FlatFileParseException.class)
                .skip(InvalidCatalogRow.class).listener(skips).build();
    }

    @Bean
    Job catalogImportJob(JobRepository jobs, Step catalogImportStep, ImportIdentity identity) {
        return new JobBuilder("serviceImport", jobs).preventRestart().listener(identity).start(catalogImportStep).build();
    }

    @Bean
    ThreadPoolTaskExecutor importExecutor(ImportSettings settings) {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1); executor.setMaxPoolSize(1); executor.setQueueCapacity(settings.queueCapacity());
        executor.setThreadNamePrefix("catalog-import-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        return executor;
    }

    @Bean("importJobLauncher")
    TaskExecutorJobLauncher importJobLauncher(JobRepository jobs, @Qualifier("importExecutor") ThreadPoolTaskExecutor executor) throws Exception {
        var launcher = new TaskExecutorJobLauncher();
        launcher.setJobRepository(jobs); launcher.setTaskExecutor(executor); launcher.afterPropertiesSet(); return launcher;
    }
}
