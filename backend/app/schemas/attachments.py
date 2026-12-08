from pydantic import BaseModel


class AttachmentResponse(BaseModel):
    id: int
    filename: str
    size: int
