-- Секрет клиента: его просит приложение Gemini. У клиента с секретом refresh-токен не меняется при обновлении.
alter table oauth_client add column secret_hash bytea;
