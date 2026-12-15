import os
from xmlrpc import client

from pymongo import MongoClient

def main():
    user = os.environ["MONGODB_USER"]
    host = os.environ["MONGODB_HOST"]
    password = os.environ["MONGODB_PASSWORD"]

    mongo_addr = f"mongodb+srv://{user}:{password}@{host}/"

    client = MongoClient(mongo_addr)
    print(client.admin.command("ping"))

if __name__ == '__main__':
    main()