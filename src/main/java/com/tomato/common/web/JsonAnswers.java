package com.tomato.common.web;

import com.tomato.common.Json;
import org.springframework.context.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.config.annotation.*;
import tools.jackson.databind.json.JsonMapper;

/** Answers in JSON, whatever the Accept header asks for. */
@Configuration
class JsonAnswers implements WebMvcConfigurer {
    @Bean
    JsonMapper jsonMapper() {
        return Json.MAPPER;
    }

    @Override
    public void configureContentNegotiation(ContentNegotiationConfigurer negotiation) {
        negotiation.ignoreAcceptHeader(true).defaultContentType(MediaType.APPLICATION_JSON, MediaType.ALL);
    }
}
