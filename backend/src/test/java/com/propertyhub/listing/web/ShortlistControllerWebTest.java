package com.propertyhub.listing.web;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.propertyhub.listing.application.ShortlistService;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.support.WebSecurityTestConfig;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ShortlistController.class)
@Import(WebSecurityTestConfig.class)
@ActiveProfiles("test")
class ShortlistControllerWebTest {

  private static final String ID = "01JDZ5B8Y3M2K7Q9W4XRT6VN0A";
  private static final String BASE = "/api/v1/me/shortlist";

  @Autowired private MockMvc mvc;
  @MockitoBean private ShortlistService shortlists;

  private static JwtRequestPostProcessor user() {
    return jwt().jwt(j -> j.subject("01USER")).authorities(new SimpleGrantedAuthority("ROLE_USER"));
  }

  @Test
  void anonymousIs401() throws Exception {
    mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
    mvc.perform(put(BASE + "/" + ID)).andExpect(status().isUnauthorized());
    mvc.perform(delete(BASE + "/" + ID)).andExpect(status().isUnauthorized());
    verifyNoInteractions(shortlists);
  }

  @Test
  void addAndRemoveAre204() throws Exception {
    mvc.perform(put(BASE + "/" + ID).with(user())).andExpect(status().isNoContent());
    verify(shortlists).add("01USER", ID);
    mvc.perform(delete(BASE + "/" + ID).with(user())).andExpect(status().isNoContent());
    verify(shortlists).remove("01USER", ID);
  }

  @Test
  void fullShortlistIs409() throws Exception {
    Mockito.doThrow(new ConflictException("SHORTLIST_FULL", "full"))
        .when(shortlists)
        .add("01USER", ID);
    mvc.perform(put(BASE + "/" + ID).with(user()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SHORTLIST_FULL"));
  }

  @Test
  void listIsPagedUpToFifty() throws Exception {
    when(shortlists.list("01USER", 0, 50)).thenReturn(new PageResponse<>(List.of(), 0, 50, 0, 0));
    mvc.perform(get(BASE + "?size=50").with(user()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.size").value(50));
    mvc.perform(get(BASE + "?size=51").with(user())).andExpect(status().isBadRequest());
    mvc.perform(put(BASE + "/not-a-ulid").with(user())).andExpect(status().isBadRequest());
  }
}
