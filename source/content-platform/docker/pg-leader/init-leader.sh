#!/bin/bash
# =============================================================================
# PostgreSQL Leader — Init Script
# =============================================================================
# Script này chạy 1 lần duy nhất khi container được tạo lần đầu
# (nằm trong /docker-entrypoint-initdb.d/).
#
# Mục đích:
#   1. Tạo replication user với quyền REPLICATION + LOGIN
#   2. Tạo replication slot cho follower (đảm bảo WAL không bị xóa sớm)
#
# Tại sao dùng replication slot thay vì chỉ wal_keep_size:
#   - wal_keep_size giữ WAL theo dung lượng → có thể không đủ nếu follower lag lâu
#   - Replication slot đảm bảo giữ WAL cho đến khi follower consume → an toàn hơn
# =============================================================================

set -e

echo "=== [Leader Init] Creating replication user: ${REPLICATION_USER} ==="

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<-EOSQL
    -- Tạo replication user
    -- REPLICATION: quyền nhận WAL stream
    -- LOGIN: quyền connect vào PG
    CREATE USER ${REPLICATION_USER} WITH REPLICATION LOGIN PASSWORD '${REPLICATION_PASSWORD}';

    -- Tạo physical replication slot cho follower
    -- Slot đảm bảo leader giữ WAL segments chưa được follower consume
    SELECT pg_create_physical_replication_slot('follower_slot');
EOSQL

echo "=== [Leader Init] Replication user and slot created successfully ==="
