from setuptools import setup

requirements = ["ignored-variable==1.0"]
install_requires = [
    "rich==13.7.1",
    'typer>=0.12',  # a range
    "tomli==2.0.1; "
    "python_version < '3.11'",
]
DESCRIPTION = """Command line tool,
with "quotes" and 'more' quotes."""

setup(
    name="cli",
    description=DESCRIPTION,
    install_requires=install_requires,
    extras_require={
        "dev": ["black==24.3.0", "mypy"],
        "fmt": ("isort==5.13.2",),
        "computed": base_deps + ["skipped==1.0"],
        **other,
        f"bad": ["skipped-too==1.0"],
        b"bytes": ["skipped-three==1.0"],
    },
    tests_require=["nose==1.3.7"],
)
