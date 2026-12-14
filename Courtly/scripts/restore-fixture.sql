create schema courtly;
create table courtly.users (id integer primary key, role varchar(20) not null check (role in ('USER','ADMIN')));
create table courtly.bookings (id integer primary key, user_id integer not null references courtly.users(id), status varchar(20) not null check (status in ('PENDING','CONFIRMED','CANCELLED')));
create table courtly.payments (id integer primary key, booking_id integer not null references courtly.bookings(id), status varchar(20) not null check (status in ('PENDING','SUCCESS','FAILED')));
insert into courtly.users values (1,'ADMIN'),(2,'USER');
insert into courtly.bookings values (1,2,'CONFIRMED');
insert into courtly.payments values (1,1,'SUCCESS');
create table courtly.recovery_checks (
    id integer primary key,
    state varchar(16) not null default 'OPEN',
    amount numeric(10,2) not null,
    note varchar(30),
    constraint recovery_state check (state in ('OPEN','CLOSED')),
    constraint recovery_amount check (amount >= 0),
    constraint recovery_note check (note is null or length(note) <= 20)
);
insert into courtly.recovery_checks values (1,'OPEN',12.50,null),(2,'CLOSED',0,'verified');
alter table courtly.recovery_checks add constraint recovery_amount_ceiling check (amount <= 1000) not valid;
create index recovery_open_idx on courtly.recovery_checks (state) where state = 'OPEN';
-- Verify the fixture actually enforces its enum check before testing the dump.
do $$
begin
    begin
        insert into courtly.recovery_checks values (3,'INVALID',1,null);
        raise exception 'CHECK did not reject invalid state';
    exception when check_violation then
        null;
    end;
end $$;
