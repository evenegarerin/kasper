import setuptools

with open("requirements.in") as handle:
    install_requires = handle.read().splitlines()

setuptools.setup(name="computed", install_requires=install_requires + ["not-literal==1.0"])
