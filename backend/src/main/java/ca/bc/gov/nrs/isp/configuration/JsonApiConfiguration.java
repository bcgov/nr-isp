package ca.bc.gov.nrs.isp.configuration;

import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.xml.MappingJackson2XmlHttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Keeps the API to JSON. JasperReports brings Jackson's XML module to read report definitions, and
 * Spring MVC would otherwise take it as a request to accept and return XML on every endpoint.
 */
@Configuration
public class JsonApiConfiguration implements WebMvcConfigurer {

  @Override
  public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
    converters.removeIf(MappingJackson2XmlHttpMessageConverter.class::isInstance);
  }
}
