#!/bin/bash
# =============================================================================
# PostgreSQL Follower — Init & Start Script
# =============================================================================
# Script này là ENTRYPOINT của follower container.
#
# Flow:
#   1. Kiểm tra /var/lib/postgresql/data đã có data chưa
#   2. Nếu chưa → pg_basebackup clone toàn bộ data từ leader
#   3. Tạo standby.signal (PG 12+ thay cho recovery.conf cũ)
#   4. Cấu hình primary_conninfo trỏ về leader
#   5. Start PostgreSQL ở chế độ hot_standby (read-only)
#
# Tại sao dùng pg_basebackup thay vì rsync:
#   - pg_basebackup là tool chính thức của PG, đảm bảo consistency
#   - Tự động handle WAL consistency point
#   - Hỗ trợ replication slot assignment
# =============================================================================

set -e

PGDATA="/var/lib/postgresql/data"
LEADER_HOST="pg-leader"
LEADER_PORT="5432"

# ─────────────────────────────────────────────────────────────────────────────
# Bước 1: Kiểm tra data directory
# ─────────────────────────────────────────────────────────────────────────────
# PG_VERSION file tồn tại = data đã được init
if [ ! -f "$PGDATA/PG_VERSION" ]; then
    echo "=== [Follower Init] No data found — cloning from leader ==="

    # Xóa sạch PGDATA (có thể có files rác từ volume mount)
    rm -rf "$PGDATA"/*

    # ─────────────────────────────────────────────────────────────────────
    # Bước 2: pg_basebackup — clone data từ leader
    # ─────────────────────────────────────────────────────────────────────
    # -h: leader hostname
    # -p: leader port
    # -U: replication user
    # -D: destination directory
    # -Fp: format = plain (copy files trực tiếp)
    # -Xs: WAL method = stream (stream WAL song song với backup)
    # -R: tự động tạo standby.signal + postgresql.auto.conf
    # -S: sử dụng replication slot (giữ WAL cho follower)
    pg_basebackup \
        -h "$LEADER_HOST" \
        -p "$LEADER_PORT" \
        -U "$PGUSER" \
        -D "$PGDATA" \
        -Fp -Xs -R \
        -S follower_slot \
        -v

    echo "=== [Follower Init] Base backup completed ==="

    # ─────────────────────────────────────────────────────────────────────
    # Bước 3: Cấu hình follower
    # ─────────────────────────────────────────────────────────────────────
    # Thêm hot_standby = on vào postgresql.auto.conf
    # hot_standby: cho phép chạy SELECT trên standby (mặc định off trước PG 14)
    cat >> "$PGDATA/postgresql.auto.conf" <<EOF

# --- Follower-specific settings ---
hot_standby = on
primary_conninfo = 'host=${LEADER_HOST} port=${LEADER_PORT} user=${PGUSER} password=${PGPASSWORD}'
primary_slot_name = 'follower_slot'
EOF

    # Đảm bảo ownership đúng (postgres user trong container)
    chown -R postgres:postgres "$PGDATA"
    chmod 700 "$PGDATA"

    echo "=== [Follower Init] Configuration complete ==="
else
    echo "=== [Follower Init] Data directory exists — starting normally ==="
fi

# ─────────────────────────────────────────────────────────────────────────────
# Bước 4: Start PostgreSQL
# ─────────────────────────────────────────────────────────────────────────────
# Chạy PG với user postgres (không phải root)
exec su - postgres -c "postgres -D $PGDATA"
