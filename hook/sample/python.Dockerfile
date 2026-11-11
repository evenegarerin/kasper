FROM python:3.13.9-alpine3.22@sha256:e5fa639e49b85986c4481e28faa2564b45aa8021413f31026c3856e5911618b1
RUN pip install --no-cache-dir --no-deps packageurl-python==0.17.6
