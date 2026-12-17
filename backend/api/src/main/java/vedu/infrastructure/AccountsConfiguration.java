package vedu.infrastructure;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import vedu.auth.application.ports.CodeGenerator;
import vedu.auth.application.ports.OneTimeCodeRepository;
import vedu.auth.application.ports.OtpSender;
import vedu.auth.application.ports.PasswordHasher;
import vedu.auth.application.ports.RateLimiter;
import vedu.auth.application.ports.RefreshTokenStore;
import vedu.auth.application.ports.SessionTokens;
import vedu.auth.application.services.AuthService;
import vedu.auth.application.services.OtpService;
import vedu.auth.application.services.SessionService;
import vedu.user.application.EmailCipher;
import vedu.user.application.UserRepository;
import vedu.user.application.UserService;

@Configuration(proxyBeanMethods = false)
class AccountsConfiguration {
  @Bean
  UserService users(UserRepository users, EmailCipher cipher) {
    return new UserService(users, cipher);
  }

  @Bean
  OtpService otp(OneTimeCodeRepository codes, CodeGenerator generator, OtpSender sender,
                 RateLimiter limits, EmailCipher cipher) {
    return new OtpService(codes, generator, sender, limits, cipher);
  }

  @Bean
  SessionService sessions(UserService users, SessionTokens tokens, RefreshTokenStore sessions) {
    return new SessionService(users, tokens, sessions);
  }

  @Bean
  AuthService auth(UserService users, PasswordHasher passwords, EmailCipher cipher,
                   SessionService sessions, OtpService otp, RateLimiter limits) {
    return new AuthService(users, passwords, cipher, sessions, otp, limits);
  }
}
