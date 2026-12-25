"""aas-model's catalog, with a module called a module.

The aas-model commit pinned in pyproject.toml still called it a station (until Dec 2026); from that commit the resources
are renamed here before anything is built from them. A later aas-model needs none of it and is taken as it is.
"""

from __future__ import annotations

import re

from aas_model import Resource
from aas_model.resource_instances import RESOURCE_FACTORIES


def _renamed(text: str) -> str:
    # The schema keeps its old address: the pinned commit's schemas have no other.
    text = re.sub(r"Station(?!State\.schema)", "Module", text)
    return re.sub(r"(?<![a-z])station(?!State\.schema)", "module", text)


def _resource(factory) -> Resource:
    resource = factory()
    export = resource.model_dump_json()
    renamed = _renamed(export)
    return resource if renamed == export else Resource.model_validate_json(renamed)


#: What makes each resource, by its name in the catalog.
RESOURCES = {_renamed(name): (lambda factory=factory: _resource(factory)) for name, factory in RESOURCE_FACTORIES.items()}
