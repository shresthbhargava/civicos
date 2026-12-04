# PostgreSQL 16 with both extensions CivicOS needs: pgvector (search) and PostGIS (ward routing)
FROM pgvector/pgvector:pg16

RUN apt-get update \
    && apt-get install -y --no-install-recommends postgresql-16-postgis-3 \
    && rm -rf /var/lib/apt/lists/*
