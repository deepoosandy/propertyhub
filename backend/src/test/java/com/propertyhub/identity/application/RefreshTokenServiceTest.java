package com.propertyhub.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.propertyhub.identity.domain.ClientType;
import com.propertyhub.identity.domain.RefreshToken;
import com.propertyhub.identity.domain.RefreshTokenRepository;
import com.propertyhub.shared.util.Hashing;
import com.propertyhub.shared.web.ApiException;
import com.propertyhub.support.MutableClock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class RefreshTokenServiceTest {

  private final MutableClock clock = MutableClock.startingAt("2026-12-03T10:00:00Z");
  private final RefreshTokenRepository repository = mock(RefreshTokenRepository.class);
  private final Map<String, RefreshToken> byHash = new HashMap<>();
  private final AtomicLong ids = new AtomicLong();
  private RefreshTokenService service;

  @BeforeEach
  void setUp() {
    service = new RefreshTokenService(repository, IdentityTestProperties.defaults(), clock);
    when(repository.saveAndFlush(any(RefreshToken.class)))
        .thenAnswer(inv -> {
          RefreshToken token = inv.getArgument(0);
          ReflectionTestUtils.setField(token, "id", ids.incrementAndGet());
          byHash.put(token.getTokenHash(), token);
          return token;
        });
    when(repository.findByTokenHashForUpdate(anyString()))
        .thenAnswer(inv -> Optional.ofNullable(byHash.get(inv.<String>getArgument(0))));
    when(repository.findByTokenHash(anyString()))
        .thenAnswer(inv -> Optional.ofNullable(byHash.get(inv.<String>getArgument(0))));
  }

  private static String codeOf(Throwable t) {
    return ((ApiException) t).getCode();
  }

  @Test
  void issuesOpaqueTokenAndStoresOnlyItsHash() {
    RefreshTokenService.Issued issued =
        service.issueNewFamily(7L, ClientType.WEB, "Mozilla/5.0 " + "x".repeat(300), "10.0.0.1");

    assertThat(issued.rawToken()).hasSizeGreaterThanOrEqualTo(43);
    assertThat(issued.maxAgeSeconds()).isEqualTo(Duration.ofDays(30).toSeconds());
    RefreshToken stored = byHash.get(Hashing.sha256Hex(issued.rawToken()));
    assertThat(stored).isNotNull();
    assertThat(stored.getTokenHash()).isNotEqualTo(issued.rawToken());
    assertThat(stored.getFamilyId()).hasSize(26);
    assertThat(stored.getExpiresAt()).isEqualTo(clock.instant().plus(Duration.ofDays(30)));
    assertThat((String) ReflectionTestUtils.getField(stored, "userAgent")).hasSize(255);
  }

  @Test
  void rotationReplacesTokenWithinTheSameFamily() {
    RefreshTokenService.Issued first = service.issueNewFamily(7L, ClientType.ANDROID, null, null);
    RefreshToken firstStored = byHash.get(Hashing.sha256Hex(first.rawToken()));

    RefreshTokenService.Rotated rotated = service.rotate(first.rawToken(), "ua", "10.0.0.2");

    assertThat(rotated.userId()).isEqualTo(7L);
    assertThat(rotated.next().rawToken()).isNotEqualTo(first.rawToken());
    assertThat(rotated.next().client()).isEqualTo(ClientType.ANDROID);
    RefreshToken next = byHash.get(Hashing.sha256Hex(rotated.next().rawToken()));
    assertThat(next.getFamilyId()).isEqualTo(firstStored.getFamilyId());
    assertThat(firstStored.wasRotated()).isTrue();
    assertThat(firstStored.getReplacedById()).isEqualTo(next.getId());
    assertThat(firstStored.getRevokedAt()).isEqualTo(clock.instant());
  }

  @Test
  void reusingARotatedTokenRevokesTheWholeFamily() {
    RefreshTokenService.Issued first = service.issueNewFamily(7L, ClientType.WEB, null, null);
    String family = byHash.get(Hashing.sha256Hex(first.rawToken())).getFamilyId();
    service.rotate(first.rawToken(), null, null);

    assertThatThrownBy(() -> service.rotate(first.rawToken(), null, null))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(RefreshTokenService.REFRESH_TOKEN_REUSED));
    verify(repository).revokeFamily(family, clock.instant());
  }

  @Test
  void revokedTokenIsInvalid() {
    RefreshTokenService.Issued first = service.issueNewFamily(7L, ClientType.WEB, null, null);
    ReflectionTestUtils.setField(
        byHash.get(Hashing.sha256Hex(first.rawToken())), "revokedAt", clock.instant());

    assertThatThrownBy(() -> service.rotate(first.rawToken(), null, null))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(RefreshTokenService.REFRESH_TOKEN_INVALID));
    verify(repository, never()).revokeFamily(anyString(), any());
  }

  @Test
  void expiredTokenIsRejected() {
    RefreshTokenService.Issued first = service.issueNewFamily(7L, ClientType.WEB, null, null);
    clock.advance(Duration.ofDays(30));

    assertThatThrownBy(() -> service.rotate(first.rawToken(), null, null))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(RefreshTokenService.REFRESH_TOKEN_EXPIRED));
  }

  @Test
  void unknownOrBlankTokenIsInvalid() {
    assertThatThrownBy(() -> service.rotate("does-not-exist", null, null))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(RefreshTokenService.REFRESH_TOKEN_INVALID));
    assertThatThrownBy(() -> service.rotate(" ", null, null))
        .satisfies(t -> assertThat(codeOf(t)).isEqualTo(RefreshTokenService.REFRESH_TOKEN_INVALID));
  }

  @Test
  void revokeOnlyAffectsTheOwnersSession() {
    RefreshTokenService.Issued issued = service.issueNewFamily(7L, ClientType.WEB, null, null);
    String family = byHash.get(Hashing.sha256Hex(issued.rawToken())).getFamilyId();

    service.revoke(issued.rawToken(), 8L);
    verify(repository, never()).revokeFamily(eq(family), any());

    service.revoke(issued.rawToken(), 7L);
    verify(repository).revokeFamily(family, clock.instant());

    service.revoke(null, 7L);
    service.revokeFamily("OTHER");
    verify(repository).revokeFamily("OTHER", clock.instant());
  }
}
