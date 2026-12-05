-- Видео к баг-репорту. Байты лежат файлом в каталоге MONETA_REPORT_FILES_DIR, имя файла — <report_id>-<n>;
-- в базе только метаданные, поэтому pg_dump видео не раздувает.
create table bug_report_video (
    report_id bigint not null references bug_report (id) on delete cascade,
    n int not null,
    mime text not null,
    size bigint not null,
    primary key (report_id, n)
);
