# PostgreSQL 16 with both extensions CivicOS needs: pgvector (search) and PostGIS (ward routing)
FROM pgvector/pgvector:pg16

# The server is upgraded in the same step: PostGIS packages are built against the newest
# 16.x release, and fail to load into an older one.
RUN apt-get update \
    && apt-get install -y --no-install-recommends postgresql-16 postgresql-16-postgis-3 \
    && rm -rf /var/lib/apt/lists/*
