FROM python:3.12-slim
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 PIP_NO_CACHE_DIR=1
WORKDIR /app
COPY requirements.txt ./
RUN pip install --no-cache-dir -r requirements.txt \
    && groupadd --gid 10001 journal \
    && useradd --uid 10001 --gid journal --no-create-home journal \
    && mkdir -p /data /app/staticfiles \
    && chown -R journal:journal /data /app
COPY --chown=journal:journal . .
USER 10001:10001
ENV DJANGO_DATA_DIR=/data
EXPOSE 8000
CMD ["sh", "./entrypoint.sh"]
