# Challan Recovery — Project Status

## Database Tables (Flyway V1–V17)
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
- `CampaignController` — `/admin/campaigns` (`/new`, `/meta`, `/preview`, `/draft`, `/{id}/launch`, `/test-whatsapp`)
- `AudienceRuleSetController` — `/admin/campaigns/rule-sets` (CRUD)
- `JourneyController` — `/admin/campaigns/{id}/journey` (view, data, save, default)
- `WhatsAppWebhookController` — `/v1/webhooks/whatsapp` (`/status`, `/inbound`)

## Services & Engine
- **Imports:** `SyncService`, `SyncJobQueue`, `ChallanImportService`, `ChallanFileImportService`, `PaymentImportService`, `PaymentFileImportService`, `UserImportService`, `UserFileImportService`
- **Admin & Auth:** `AppUserDetailsService`, `LoginAttemptService`, `TwoFactorService`, `AuditService`
- **Campaigns:** `CampaignAudienceService`, `AudienceRuleSetService`, `JourneyService`, `JourneyEngine`, `CampaignSendService`, `CampaignSendScheduler`, `CampaignWorker`, `SendingWindow`, `CampaignAttributionService`
- **Channels:** `WhatsAppClient`, `WhatsAppSender`, `WhatsAppWebhookService`, `SmsSender`, `VoiceSender`

## Async Processing, Caching & Logging
- **RabbitMQ:** `CampaignRabbitConfig` (`campaign.step`, `campaign.step.dlq`, `campaign.launch`); lease-based 5s scheduler publishes due IDs to `CampaignWorker`
- **Redis Cache:** `@EnableCaching` (`5m` TTL) for `preview`, `divisions`, `offences`, `languages`, `sources`, `latestSync`; `saveDraft` reads cached preview estimates
- **Campaign UI:** Instant render on `/admin/campaigns/new` with async `/meta` & preview loader; canvas loader with retry on `/journey`; saving state on buttons
- **Logging:** `CampaignRunLog` → `logs/campaign-run.log`; `CampaignOverviewLog` → `logs/campaign-overview.log` (`logback-spring.xml`)
