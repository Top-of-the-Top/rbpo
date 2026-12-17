package vedu.shared.broker.api;

public sealed interface EmailJob permits SendEmailMessage, SendAssignmentMessage {}
