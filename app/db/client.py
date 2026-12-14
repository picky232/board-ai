from pymongo import MongoClient
from app.config import MONGODB_URI

client = MongoClient(MONGODB_URI)
db = client["board"]

posts = db["posts"]
comments = db["comments"]
chunks = db["chunks"]