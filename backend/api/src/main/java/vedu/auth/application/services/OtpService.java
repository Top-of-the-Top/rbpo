package vedu.auth.application.services;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;

import vedu.auth.application.dto.Challenge;
import vedu.auth.application.ports.CodeGenerator;
import vedu.auth.application.ports.Encrypter;
import vedu.auth.application.ports.OneTimeCodeRepository;
import vedu.auth.application.ports.OtpDelivery;
import vedu.auth.application.ports.OtpSender;
import vedu.auth.application.ports.RateLimiter;
import vedu.auth.domain.OneTimeCode;
import vedu.auth.domain.OneTimeCode.Purpose;
import vedu.auth.domain.errors.InvalidCodeException;

@Service
public class OtpService implements OtpDelivery {
  private static final Duration TTL = Duration.ofMinutes(5);
  private static final int MAX_ATTEMPTS = 5;
  private final OneTimeCodeRepository codes;
  private final CodeGenerator generator;
  private final OtpSender sender;
  private final RateLimiter limits;
  private final Encrypter encrypter;

  public OtpService(OneTimeCodeRepository codes, CodeGenerator generator, OtpSender sender,
                    RateLimiter limits, Encrypter encrypter) {
    this.codes = codes;
    this.generator = generator;
    this.sender = sender;
    this.limits = limits;
    this.encrypter = encrypter;
  }

  Challenge start(OneTimeCode pending) {
    return issue(null, pending);
  }

  public Challenge resend(UUID previous) {
    return issue(previous, codes.get(previous).orElseThrow(InvalidCodeException::new));
  }

  private Challenge issue(UUID previous, OneTimeCode pending) {
    String identity = switch (pending.purpose()) {
      case REGISTER, NOTICE -> "register:" + pending.encryptedEmail();
      case UNKNOWN, RECOVER -> "recover:" + pending.username();
      case CHANGE, LOGIN -> "account:" + pending.username();
    };
    limits.acquire("mail", identity, 3, Duration.ofMinutes(5));
    var id = UUID.randomUUID();
    var expiresAt = Instant.now().plus(TTL);
    if (!codes.replace(previous, id, pending, TTL, MAX_ATTEMPTS)) throw new InvalidCodeException();
    try {
      sender.publish(id, expiresAt);
    } catch (RuntimeException ex) {
      codes.cancel(id);
      throw ex;
    }
    return new Challenge(id, expiresAt);
  }

  OneTimeCode consume(UUID id, String code, Purpose... allowed) {
    var pending = codes.get(id).orElseThrow(InvalidCodeException::new);
    boolean correct = MessageDigest.isEqual(generator.derive(id).getBytes(StandardCharsets.US_ASCII),
        code.getBytes(StandardCharsets.US_ASCII));
    boolean accepted = correct && java.util.Arrays.asList(allowed).contains(pending.purpose());
    if (!codes.attempt(id, accepted)) throw new InvalidCodeException();
    return pending;
  }

  public Optional<Letter> resolve(UUID id) {
    return codes.get(id).filter(data -> data.purpose() != Purpose.UNKNOWN)
        .map(data -> new Letter(encrypter.decrypt(data.encryptedEmail()),
            data.purpose() == Purpose.NOTICE ? null : generator.derive(id)));
  }
}
