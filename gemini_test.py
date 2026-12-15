from google import genai

client = genai.Client()

response = client.models.generate_content(
    model="gemini-4-hydrogen",
    contents="안녕! 너는 누구야? 한국어로 짧게 소개해 줘."
)

print(response.text)