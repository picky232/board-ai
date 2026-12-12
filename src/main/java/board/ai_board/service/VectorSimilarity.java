package board.ai_board.service;

public final class VectorSimilarity {
    
    private VectorSimilarity() {}

    /** 두 벡터의 방향이 얼마나 비슷한지 계산한다. 1에 가까울수록 방향이 비슷하다. */
    public static double cosineSimilarity(double[] a, double[] b) {
        
        if (a == null || b == null || a.length == 0 || a.length != b.length) {
            throw new IllegalArgumentException("두 벡터는 비어 있지 않고 차원이 같아야 합니다.");
        }

        double dotProduct = 0.0;
        double squaredLengthA = 0.0;
        double squaredLengthB = 0.0;

        // 같은 위치의 성분을 곱해 내적을 구하고, 각 벡터 길이의 제곱도 함께 계산한다.
        for (int i = 0; i < a.length; i++) {
            dotProduct += a[i] * b[i];
            squaredLengthA += a[i] * a[i];
            squaredLengthB += b[i] * b[i];
        }

        // 한 벡터의 길이가 0이면 분모가 0이 되어 유사도를 계산할 수 없다.
        if (squaredLengthA == 0.0 || squaredLengthB == 0.0) {
            throw new IllegalArgumentException("길이가 0인 벡터는 비교할 수 없습니다.");
        }

        // 길이의 제곱에 제곱근을 적용한 뒤 내적을 두 길이의 곱으로 나눈다.
        return dotProduct / (Math.sqrt(squaredLengthA) * Math.sqrt(squaredLengthB));
    }
}
