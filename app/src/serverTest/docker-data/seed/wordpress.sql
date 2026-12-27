create database if not exists wordpress;
use wordpress;
create table wp_posts (id int auto_increment primary key, author int, title varchar(200), body text, status varchar(20), created timestamp default current_timestamp, key status_idx (status), key author_idx (author));
create table wp_users (id int auto_increment primary key, login varchar(60) unique, user_pass varchar(255), email varchar(100));
create table `odd name` (id int primary key, note varchar(50));
insert into wp_users (login, user_pass, email) select concat('user', a.n * 10 + b.n), md5(rand()), 'x@example.test' from (select 0 n union select 1 union select 2 union select 3 union select 4 union select 5 union select 6 union select 7 union select 8 union select 9) a, (select 0 n union select 1 union select 2 union select 3 union select 4 union select 5 union select 6 union select 7 union select 8 union select 9) b;
insert into wp_posts (author, title, body, status) select u.id, concat('Post ', u.id), concat(repeat('text ', 100), '\n', 'second\tline'), if(u.id % 2, 'publish', 'draft') from wp_users u, wp_users v limit 8000;
insert into `odd name` values (1, 'a''b'), (2, null);
analyze table wp_posts, wp_users;
