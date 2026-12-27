package com.tomato.common.web;

import com.tomato.common.Json;
import java.io.IOException;
import org.apache.catalina.connector.*;
import org.apache.catalina.valves.ErrorReportValve;
import org.slf4j.LoggerFactory;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.*;

/** Gives the errors of the web server the format of the API. */
@Configuration
class TomcatConfig {
    @Bean
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> errorFormat() {
        return factory -> factory.addContextCustomizers(
                context -> context.getParent().getPipeline().addValve(new JsonErrors()));
    }

    /** Writes the error of a request that the web server refused. */
    private static class JsonErrors extends ErrorReportValve {
        @Override
        protected void report(Request request, Response response, Throwable error) {
            if (response.getStatus() < 400 || response.getContentWritten() > 0 || !response.setErrorReported()) return;
            try {
                response.setContentType("application/json");
                var writer = response.getReporter();
                if (writer != null)
                    writer.write(Json.write(
                            ErrorHandler.refused(response.getStatus()).getBody()));
                response.finishResponse();
            } catch (IOException e) {
                LoggerFactory.getLogger(TomcatConfig.class).debug("Client left before the error was sent.");
            }
        }
    }
}
