# Challan Recovery — Project Status

## Database Tables (Flyway V1–V16)
- **Core:** `challan`, `payment`, `citizen`, `vehicle`, `contact_attempt`
- **Sync & Import:** `sync_run`, `rejected_record`, `sync_job`
- **Admin & Auth:** `app_user`, `audit_log`, `backup_code`
- **Campaigns:** `campaign`, `audience_rule_set`, `campaign_audience`, `campaign_audience_challan`, `message_log`, `payment_attribution`

## JPA Entities
- `Challan`, `Payment`, `Citizen`, `Vehicle`, `ContactAttempt`
- `SyncRun`, `RejectedRecord`
- `AppUser`, `AuditLog`, `BackupCode`
- `Campaign`, `AudienceRuleSet`, `CampaignAudience`, `CampaignAudienceChallan`, `MessageLog`, `PaymentAttribution`

## Controllers & Endpoints
- `LoginController` — `/login`
- `AdminController` — `/admin` (home, users, audit)
- `TwoFactorController` — `/admin/2fa`
- `ChallanUploadController` — `/admin/data-sync` (API triggers, challan/payment/users uploads, run history, payment impact)
- `SyncController` — `/v1/admin/sync` (OAuth2 API sync)
- `CampaignController` — `/admin/campaigns` (`/new`, `/preview`, `/draft`, `/{id}/launch`, `/test-whatsapp`)
- `AudienceRuleSetController` — `/admin/campaigns/rule-sets` (CRUD)
- `JourneyController` — `/admin/campaigns/{id}/journey` (view, data, save, default)
- `WhatsAppWebhookController` — `/v1/webhooks/whatsapp` (`/status`, `/inbound`)

## Services & Engine
- **Imports:** `SyncService`, `SyncJobQueue`, `ChallanImportService`, `ChallanFileImportService`, `PaymentImportService`, `PaymentFileImportService`, `UserImportService`, `UserFileImportService`
- **Admin & Auth:** `AppUserDetailsService`, `LoginAttemptService`, `TwoFactorService`, `AuditService`
- **Campaigns:** `CampaignAudienceService`, `AudienceRuleSetService`, `JourneyService`, `JourneyEngine`, `CampaignSendService`, `CampaignSendScheduler`, `SendingWindow`, `CampaignAttributionService`
- **Channels:** `WhatsAppClient`, `WhatsAppSender`, `WhatsAppWebhookService`, `SmsSender`, `VoiceSender`

## Campaign Logging
- `CampaignRunLog` → `logs/campaign-run.log` (per-event detailed run log)
- `CampaignOverviewLog` → `logs/campaign-overview.log` (per-step summary flushed on `batchEnd`)
- Configured via `src/main/resources/logback-spring.xml`
