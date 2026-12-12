package com.yizhaoqi.smartpai.config;

import com.yizhaoqi.smartpai.model.RegistrationMode;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.auth")
public class AppAuthProperties {

    private final Registration registration = new Registration();
    private final InviteBenefit inviteBenefit = new InviteBenefit();

    public InviteBenefit getInviteBenefit() { return inviteBenefit; }

    @lombok.Data
    public static class InviteBenefit {
        private long llmTokens = 10_000;
        private long embeddingTokens = 10_000;
    }

    public Registration getRegistration() {
        return registration;
    }

    public static class Registration {
        private RegistrationMode mode = RegistrationMode.INVITE_ONLY;
        private boolean inviteRequired = true;

        public RegistrationMode getMode() {
            return mode;
        }

        public void setMode(RegistrationMode mode) {
            this.mode = mode;
        }

        public boolean isInviteRequired() {
            return inviteRequired;
        }

        public void setInviteRequired(boolean inviteRequired) {
            this.inviteRequired = inviteRequired;
        }
    }
}
