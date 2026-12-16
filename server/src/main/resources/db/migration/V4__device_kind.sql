-- Вид устройства: приложение или вкладка веб-версии. Веб-устройства не считаются последним устройством владельца
-- и отзываются сервером после простоя.
alter table device add column kind text not null default 'app' check (kind in ('app', 'web'));
