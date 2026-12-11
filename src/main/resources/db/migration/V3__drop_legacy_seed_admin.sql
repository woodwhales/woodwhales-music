-- 仅删除 V2 预置的 legacy admin（密码哈希为 V2 中的固定值，明文无人知晓）
-- 用户已自行修改过密码（哈希不同）则不受影响
DELETE FROM sys_user
WHERE username = 'admin'
  AND password = '$2a$10$/9jihkf72qwMw7eSbhEEHOQhPmUZZcZA68uLRFCSUltMCWbWhvS5W';
