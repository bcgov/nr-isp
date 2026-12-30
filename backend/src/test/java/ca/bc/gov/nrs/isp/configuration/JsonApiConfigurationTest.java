package ca.bc.gov.nrs.isp.configuration;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ca.bc.gov.nrs.isp.security.IspRoles;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** The API speaks JSON only, although Jackson's XML module is on the classpath. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class JsonApiConfigurationTest {

  @Autowired private MockMvc mvc;

  @Test
  void anAnswerIsNeverXml() throws Exception {
    mvc.perform(get("/api/session/me").accept(MediaType.APPLICATION_XML).with(jwt()))
        .andExpect(status().isNotAcceptable());
    mvc.perform(
            get("/api/session/me")
                .accept(MediaType.APPLICATION_XML, MediaType.ALL)
                .with(jwt()))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
  }

  @Test
  void anXmlBodyIsRefused() throws Exception {
    mvc.perform(
            post("/api/mills")
                .contentType(MediaType.APPLICATION_XML)
                .content("<NewMill/>")
                .with(jwt().authorities(new SimpleGrantedAuthority(IspRoles.ISP_ADMIN))))
        .andExpect(status().isUnsupportedMediaType());
  }
}
