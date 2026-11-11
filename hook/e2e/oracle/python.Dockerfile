# Python image for the requirements oracle and the payload checker.
# Every package is pinned and installed without dependency resolution.
FROM python:3.13.9-alpine3.22
RUN pip install --no-cache-dir --no-deps \
        pip-requirements-parser==32.0.1 \
        packaging==26.3 \
        pyparsing==3.3.3 \
        packageurl-python==0.17.6 \
        PyYAML==6.0.3
