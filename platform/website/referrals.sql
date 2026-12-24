-- Сводка за всё время. Сначала группируем события отдельно от регистраций.
WITH events AS (
    SELECT referral, 1 AS visits, 0 AS started, 0 AS confirmed FROM referral_visit
    UNION ALL
    SELECT referral, 0, 1, CASE WHEN state = 'COMPLETED' THEN 1 ELSE 0 END
    FROM registration_session WHERE referral IS NOT NULL
)
SELECT referral, SUM(visits) AS visits, SUM(started) AS started, SUM(confirmed) AS confirmed
FROM events GROUP BY referral ORDER BY confirmed DESC, visits DESC, referral;

-- Привязка источника к аккаунту. Только для администратора.
SELECT a.username, r.referral, r.created_at, r.completed_at
FROM registration_session r JOIN account_credentials a USING (platform_user_id)
WHERE r.referral IS NOT NULL ORDER BY r.created_at DESC;
