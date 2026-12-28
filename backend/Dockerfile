FROM python:3.12-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    KESTREL_DATA_DIR=/data

WORKDIR /app
COPY requirements.txt ./
RUN pip install --no-cache-dir -r requirements.txt
COPY kestrel ./kestrel

VOLUME ["/data"]
EXPOSE 8787
CMD ["uvicorn", "kestrel.main:create_app", "--factory", "--host", "0.0.0.0", "--port", "8787"]
