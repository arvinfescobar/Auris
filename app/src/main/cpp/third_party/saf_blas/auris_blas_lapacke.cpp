#include "cblas.h"
#include "lapacke.h"

#include <Eigen/Dense>
#include <Eigen/Eigenvalues>
#include <Eigen/LU>
#include <Eigen/Cholesky>
#include <Eigen/QR>
#include <Eigen/SVD>

#include <algorithm>
#include <cmath>
#include <complex>
#include <cstring>
#include <type_traits>
#include <vector>

namespace {

using cf_t = std::complex<float>;
using cd_t = std::complex<double>;

static_assert(sizeof(lapack_complex_float) == sizeof(cf_t), "Complex float layout mismatch");
static_assert(sizeof(lapack_complex_double) == sizeof(cd_t), "Complex double layout mismatch");

template <typename Scalar>
using ColMat = Eigen::Matrix<Scalar, Eigen::Dynamic, Eigen::Dynamic, Eigen::ColMajor>;

template <typename Scalar>
inline void loadMatrix(int matrix_layout, int rows, int cols, const Scalar* src, int ld, ColMat<Scalar>& dst) {
    dst.resize(rows, cols);
    if (matrix_layout == CblasColMajor) {
        for (int j = 0; j < cols; ++j) {
            for (int i = 0; i < rows; ++i) {
                dst(i, j) = src[j * ld + i];
            }
        }
    } else {
        for (int i = 0; i < rows; ++i) {
            for (int j = 0; j < cols; ++j) {
                dst(i, j) = src[i * ld + j];
            }
        }
    }
}

template <typename Scalar>
inline void storeMatrix(int matrix_layout, int rows, int cols, const ColMat<Scalar>& src, Scalar* dst, int ld) {
    if (matrix_layout == CblasColMajor) {
        for (int j = 0; j < cols; ++j) {
            for (int i = 0; i < rows; ++i) {
                dst[j * ld + i] = src(i, j);
            }
        }
    } else {
        for (int i = 0; i < rows; ++i) {
            for (int j = 0; j < cols; ++j) {
                dst[i * ld + j] = src(i, j);
            }
        }
    }
}

template <typename Scalar>
void gemmImpl(
    CBLAS_LAYOUT layout, CBLAS_TRANSPOSE transA, CBLAS_TRANSPOSE transB,
    int M, int N, int K,
    Scalar alpha, const Scalar* A, int lda,
    const Scalar* B, int ldb,
    Scalar beta, Scalar* C, int ldc
) {
    if (M <= 0 || N <= 0 || K < 0) return;

    const int rowsA = (transA == CblasNoTrans) ? M : K;
    const int colsA = (transA == CblasNoTrans) ? K : M;
    const int rowsB = (transB == CblasNoTrans) ? K : N;
    const int colsB = (transB == CblasNoTrans) ? N : K;

    ColMat<Scalar> matA, matB, matC;
    loadMatrix(layout, rowsA, colsA, A, lda, matA);
    loadMatrix(layout, rowsB, colsB, B, ldb, matB);
    loadMatrix(layout, M, N, C, ldc, matC);

    ColMat<Scalar> opA(M, K);
    if (transA == CblasNoTrans) {
        opA = matA;
    } else if (transA == CblasTrans) {
        opA = matA.transpose();
    } else {
        opA = matA.adjoint();
    }

    ColMat<Scalar> opB(K, N);
    if (transB == CblasNoTrans) {
        opB = matB;
    } else if (transB == CblasTrans) {
        opB = matB.transpose();
    } else {
        opB = matB.adjoint();
    }

    if (beta == Scalar(0)) {
        matC = alpha * (opA * opB);
    } else {
        matC = alpha * (opA * opB) + beta * matC;
    }
    storeMatrix(layout, M, N, matC, C, ldc);
}

template <typename Scalar>
lapack_int gesvImpl(
    int matrix_layout, lapack_int n, lapack_int nrhs,
    Scalar* a, lapack_int lda, lapack_int* ipiv,
    Scalar* b, lapack_int ldb
) {
    if (n <= 0 || nrhs <= 0 || !a || !b) return -1;
    ColMat<Scalar> matA, matB;
    loadMatrix(matrix_layout, n, n, a, lda, matA);
    loadMatrix(matrix_layout, n, nrhs, b, ldb, matB);

    Eigen::PartialPivLU<ColMat<Scalar>> lu(matA);
    const ColMat<Scalar> x = lu.solve(matB);
    if (ipiv) {
        for (int i = 0; i < n; ++i) ipiv[i] = i + 1;
    }
    storeMatrix(matrix_layout, n, nrhs, x, b, ldb);
    return 0;
}

template <typename Scalar>
lapack_int posvImpl(
    int matrix_layout, char uplo, lapack_int n, lapack_int nrhs,
    Scalar* a, lapack_int lda, Scalar* b, lapack_int ldb
) {
    if (n <= 0 || nrhs <= 0 || !a || !b) return -1;
    ColMat<Scalar> matA, matB;
    loadMatrix(matrix_layout, n, n, a, lda, matA);
    loadMatrix(matrix_layout, n, nrhs, b, ldb, matB);

    const bool isLower = (uplo == 'L' || uplo == 'l' || static_cast<int>(uplo) == CblasLower);
    for (int i = 0; i < n; ++i) {
        for (int j = i + 1; j < n; ++j) {
            if (isLower) {
                matA(i, j) = Eigen::numext::conj(matA(j, i));
            } else {
                matA(j, i) = Eigen::numext::conj(matA(i, j));
            }
        }
    }

    Eigen::LLT<ColMat<Scalar>> llt(matA);
    if (llt.info() != Eigen::Success) {
        return 1;
    }
    const ColMat<Scalar> x = llt.solve(matB);
    storeMatrix(matrix_layout, n, nrhs, x, b, ldb);
    return 0;
}

template <typename Scalar>
lapack_int potrfImpl(int matrix_layout, char uplo, lapack_int n, Scalar* a, lapack_int lda) {
    if (n <= 0 || !a) return -1;
    ColMat<Scalar> matA;
    loadMatrix(matrix_layout, n, n, a, lda, matA);

    const bool isLower = (uplo == 'L' || uplo == 'l' || static_cast<int>(uplo) == CblasLower);
    for (int i = 0; i < n; ++i) {
        for (int j = i + 1; j < n; ++j) {
            if (isLower) {
                matA(i, j) = Eigen::numext::conj(matA(j, i));
            } else {
                matA(j, i) = Eigen::numext::conj(matA(i, j));
            }
        }
    }

    Eigen::LLT<ColMat<Scalar>> llt(matA);
    if (llt.info() != Eigen::Success) {
        return 1;
    }
    ColMat<Scalar> res = isLower ? ColMat<Scalar>(llt.matrixL()) : ColMat<Scalar>(llt.matrixU());
    storeMatrix(matrix_layout, n, n, res, a, lda);
    return 0;
}

// We stash inverse in-place or via LU; for getrf+getri used by SAF:
// saf_utility_veclib calls getrf only in ?det (checking diagonal product & ipiv)
// and in ?inv (?getrf followed immediately by ?getri).
// Using explicit Gaussian elimination with partial pivoting (PA = LU in-place)
// keeps getrf & getri 100% LAPACK-exact for determinants AND inversions!
template <typename Scalar>
lapack_int getrfImpl(int matrix_layout, lapack_int m, lapack_int n, Scalar* a, lapack_int lda, lapack_int* ipiv) {
    if (m <= 0 || n <= 0 || !a || !ipiv) return -1;
    ColMat<Scalar> mat;
    loadMatrix(matrix_layout, m, n, a, lda, mat);

    const int kMax = std::min(m, n);
    lapack_int info = 0;
    for (int k = 0; k < kMax; ++k) {
        int piv = k;
        double maxAbs = std::abs(mat(k, k));
        for (int i = k + 1; i < m; ++i) {
            double v = std::abs(mat(i, k));
            if (v > maxAbs) {
                maxAbs = v;
                piv = i;
            }
        }
        ipiv[k] = piv + 1; // 1-based LAPACK convention
        if (piv != k) {
            mat.row(k).swap(mat.row(piv));
        }
        if (std::abs(mat(k, k)) < 1e-30) {
            if (info == 0) info = k + 1;
        } else {
            for (int i = k + 1; i < m; ++i) {
                mat(i, k) /= mat(k, k);
                const Scalar mult = mat(i, k);
                for (int j = k + 1; j < n; ++j) {
                    mat(i, j) -= mult * mat(k, j);
                }
            }
        }
    }
    storeMatrix(matrix_layout, m, n, mat, a, lda);
    return info;
}

template <typename Scalar>
lapack_int getriImpl(
    int matrix_layout, lapack_int n, Scalar* a, lapack_int lda,
    const lapack_int* ipiv, Scalar* work, lapack_int lwork
) {
    if (lwork == -1) {
        if (work) work[0] = Scalar(std::max(1, n));
        return 0;
    }
    if (n <= 0 || !a || !ipiv) return -1;
    ColMat<Scalar> luMat;
    loadMatrix(matrix_layout, n, n, a, lda, luMat);

    // Reconstruct A from P*A = L*U or invert L*U directly: (L*U)^-1 * P = U^-1 * L^-1 * P
    ColMat<Scalar> L = ColMat<Scalar>::Identity(n, n);
    ColMat<Scalar> U = ColMat<Scalar>::Zero(n, n);
    for (int i = 0; i < n; ++i) {
        for (int j = 0; j < n; ++j) {
            if (j < i) {
                L(i, j) = luMat(i, j);
            } else {
                U(i, j) = luMat(i, j);
            }
        }
    }
    ColMat<Scalar> A = L * U;
    // Undo row permutations backwards
    for (int k = n - 1; k >= 0; --k) {
        int piv = ipiv[k] - 1;
        if (piv != k && piv >= 0 && piv < n) {
            A.row(k).swap(A.row(piv));
        }
    }
    Eigen::FullPivLU<ColMat<Scalar>> solver(A);
    if (!solver.isInvertible()) {
        return 1;
    }
    ColMat<Scalar> invA = solver.inverse();
    storeMatrix(matrix_layout, n, n, invA, a, lda);
    return 0;
}

template <typename Scalar, typename RealScalar>
lapack_int gesvdImpl(
    int matrix_layout, char jobu, char jobvt,
    lapack_int m, lapack_int n,
    Scalar* a, lapack_int lda, RealScalar* s,
    Scalar* u, lapack_int ldu,
    Scalar* vt, lapack_int ldvt,
    Scalar* work, lapack_int lwork
) {
    if (lwork == -1) {
        if (work) work[0] = Scalar(std::max(1, 5 * std::max(m, n)));
        return 0;
    }
    if (m <= 0 || n <= 0 || !a || !s) return -1;

    ColMat<Scalar> matA;
    loadMatrix(matrix_layout, m, n, a, lda, matA);

    unsigned int flags = 0;
    const bool wantFullU = (jobu == 'A' || jobu == 'a');
    const bool wantThinU = (jobu == 'S' || jobu == 's');
    const bool wantFullV = (jobvt == 'A' || jobvt == 'a');
    const bool wantThinV = (jobvt == 'S' || jobvt == 's');

    if (wantFullU) flags |= Eigen::ComputeFullU;
    else if (wantThinU) flags |= Eigen::ComputeThinU;

    if (wantFullV) flags |= Eigen::ComputeFullV;
    else if (wantThinV) flags |= Eigen::ComputeThinV;

    Eigen::JacobiSVD<ColMat<Scalar>> svd(matA, flags);
    const auto& sing = svd.singularValues();
    const int k = std::min(m, n);
    for (int i = 0; i < k; ++i) {
        s[i] = sing(i);
    }
    if (u && (wantFullU || wantThinU)) {
        const ColMat<Scalar> uSub = svd.matrixU().leftCols(wantFullU ? m : k);
        storeMatrix(matrix_layout, m, wantFullU ? m : k, uSub, u, ldu);
    }
    if (vt && (wantFullV || wantThinV)) {
        const ColMat<Scalar> vtSub = svd.matrixV().adjoint().topRows(wantFullV ? n : k);
        storeMatrix(matrix_layout, wantFullV ? n : k, n, vtSub, vt, ldvt);
    }
    return 0;
}

} // namespace

extern "C" {

void cblas_scopy(const int N, const float *X, const int incX, float *Y, const int incY) {
    for (int i = 0; i < N; ++i) Y[i * incY] = X[i * incX];
}

void cblas_dcopy(const int N, const double *X, const int incX, double *Y, const int incY) {
    for (int i = 0; i < N; ++i) Y[i * incY] = X[i * incX];
}

void cblas_ccopy(const int N, const void *X, const int incX, void *Y, const int incY) {
    const auto* x = reinterpret_cast<const cf_t*>(X);
    auto* y = reinterpret_cast<cf_t*>(Y);
    for (int i = 0; i < N; ++i) y[i * incY] = x[i * incX];
}

void cblas_zcopy(const int N, const void *X, const int incX, void *Y, const int incY) {
    const auto* x = reinterpret_cast<const cd_t*>(X);
    auto* y = reinterpret_cast<cd_t*>(Y);
    for (int i = 0; i < N; ++i) y[i * incY] = x[i * incX];
}

void cblas_sswap(const int N, float *X, const int incX, float *Y, const int incY) {
    for (int i = 0; i < N; ++i) std::swap(X[i * incX], Y[i * incY]);
}

void cblas_cswap(const int N, void *X, const int incX, void *Y, const int incY) {
    auto* x = reinterpret_cast<cf_t*>(X);
    auto* y = reinterpret_cast<cf_t*>(Y);
    for (int i = 0; i < N; ++i) std::swap(x[i * incX], y[i * incY]);
}

void cblas_saxpy(const int N, const float alpha, const float *X, const int incX, float *Y, const int incY) {
    for (int i = 0; i < N; ++i) Y[i * incY] += alpha * X[i * incX];
}

void cblas_daxpy(const int N, const double alpha, const double *X, const int incX, double *Y, const int incY) {
    for (int i = 0; i < N; ++i) Y[i * incY] += alpha * X[i * incX];
}

void cblas_caxpy(const int N, const void *alpha, const void *X, const int incX, void *Y, const int incY) {
    const cf_t a = *reinterpret_cast<const cf_t*>(alpha);
    const auto* x = reinterpret_cast<const cf_t*>(X);
    auto* y = reinterpret_cast<cf_t*>(Y);
    for (int i = 0; i < N; ++i) y[i * incY] += a * x[i * incX];
}

void cblas_zaxpy(const int N, const void *alpha, const void *X, const int incX, void *Y, const int incY) {
    const cd_t a = *reinterpret_cast<const cd_t*>(alpha);
    const auto* x = reinterpret_cast<const cd_t*>(X);
    auto* y = reinterpret_cast<cd_t*>(Y);
    for (int i = 0; i < N; ++i) y[i * incY] += a * x[i * incX];
}

void cblas_sscal(const int N, const float alpha, float *X, const int incX) {
    for (int i = 0; i < N; ++i) X[i * incX] *= alpha;
}

void cblas_dscal(const int N, const double alpha, double *X, const int incX) {
    for (int i = 0; i < N; ++i) X[i * incX] *= alpha;
}

void cblas_cscal(const int N, const void *alpha, void *X, const int incX) {
    const cf_t a = *reinterpret_cast<const cf_t*>(alpha);
    auto* x = reinterpret_cast<cf_t*>(X);
    for (int i = 0; i < N; ++i) x[i * incX] *= a;
}

void cblas_zscal(const int N, const void *alpha, void *X, const int incX) {
    const cd_t a = *reinterpret_cast<const cd_t*>(alpha);
    auto* x = reinterpret_cast<cd_t*>(X);
    for (int i = 0; i < N; ++i) x[i * incX] *= a;
}

float cblas_sdot(const int N, const float *X, const int incX, const float *Y, const int incY) {
    float sum = 0.0f;
    for (int i = 0; i < N; ++i) sum += X[i * incX] * Y[i * incY];
    return sum;
}

void cblas_cdotu_sub(const int N, const void *X, const int incX, const void *Y, const int incY, void *dotu) {
    const auto* x = reinterpret_cast<const cf_t*>(X);
    const auto* y = reinterpret_cast<const cf_t*>(Y);
    cf_t sum(0.0f, 0.0f);
    for (int i = 0; i < N; ++i) sum += x[i * incX] * y[i * incY];
    *reinterpret_cast<cf_t*>(dotu) = sum;
}

void cblas_cdotc_sub(const int N, const void *X, const int incX, const void *Y, const int incY, void *dotc) {
    const auto* x = reinterpret_cast<const cf_t*>(X);
    const auto* y = reinterpret_cast<const cf_t*>(Y);
    cf_t sum(0.0f, 0.0f);
    for (int i = 0; i < N; ++i) sum += std::conj(x[i * incX]) * y[i * incY];
    *reinterpret_cast<cf_t*>(dotc) = sum;
}

CBLAS_INDEX cblas_isamax(const int N, const float *X, const int incX) {
    if (N <= 0) return 0;
    int best = 0;
    float bestVal = std::fabs(X[0]);
    for (int i = 1; i < N; ++i) {
        float v = std::fabs(X[i * incX]);
        if (v > bestVal) { bestVal = v; best = i; }
    }
    return static_cast<CBLAS_INDEX>(best);
}

CBLAS_INDEX cblas_idamax(const int N, const double *X, const int incX) {
    if (N <= 0) return 0;
    int best = 0;
    double bestVal = std::fabs(X[0]);
    for (int i = 1; i < N; ++i) {
        double v = std::fabs(X[i * incX]);
        if (v > bestVal) { bestVal = v; best = i; }
    }
    return static_cast<CBLAS_INDEX>(best);
}

CBLAS_INDEX cblas_icamax(const int N, const void *X, const int incX) {
    if (N <= 0) return 0;
    const auto* x = reinterpret_cast<const cf_t*>(X);
    int best = 0;
    float bestVal = std::fabs(x[0].real()) + std::fabs(x[0].imag());
    for (int i = 1; i < N; ++i) {
        float v = std::fabs(x[i * incX].real()) + std::fabs(x[i * incX].imag());
        if (v > bestVal) { bestVal = v; best = i; }
    }
    return static_cast<CBLAS_INDEX>(best);
}

CBLAS_INDEX cblas_izamax(const int N, const void *X, const int incX) {
    if (N <= 0) return 0;
    const auto* x = reinterpret_cast<const cd_t*>(X);
    int best = 0;
    double bestVal = std::fabs(x[0].real()) + std::fabs(x[0].imag());
    for (int i = 1; i < N; ++i) {
        double v = std::fabs(x[i * incX].real()) + std::fabs(x[i * incX].imag());
        if (v > bestVal) { bestVal = v; best = i; }
    }
    return static_cast<CBLAS_INDEX>(best);
}

void cblas_cgemv(
    const CBLAS_LAYOUT Layout,
    const CBLAS_TRANSPOSE TransA,
    const int M,
    const int N,
    const void *alpha,
    const void *A,
    const int lda,
    const void *X,
    const int incX,
    const void *beta,
    void *Y,
    const int incY
) {
    const cf_t a = *reinterpret_cast<const cf_t*>(alpha);
    const cf_t b = *reinterpret_cast<const cf_t*>(beta);
    const auto* xPtr = reinterpret_cast<const cf_t*>(X);
    auto* yPtr = reinterpret_cast<cf_t*>(Y);

    ColMat<cf_t> matA;
    loadMatrix(Layout, M, N, reinterpret_cast<const cf_t*>(A), lda, matA);

    const int lenX = (TransA == CblasNoTrans) ? N : M;
    const int lenY = (TransA == CblasNoTrans) ? M : N;

    Eigen::VectorXcf vecX(lenX);
    for (int i = 0; i < lenX; ++i) vecX(i) = xPtr[i * incX];

    Eigen::VectorXcf vecY(lenY);
    for (int i = 0; i < lenY; ++i) vecY(i) = (b == cf_t(0.0f, 0.0f)) ? cf_t(0.0f, 0.0f) : yPtr[i * incY];

    Eigen::VectorXcf res;
    if (TransA == CblasNoTrans) {
        res = a * (matA * vecX) + b * vecY;
    } else if (TransA == CblasTrans) {
        res = a * (matA.transpose() * vecX) + b * vecY;
    } else {
        res = a * (matA.adjoint() * vecX) + b * vecY;
    }

    for (int i = 0; i < lenY; ++i) yPtr[i * incY] = res(i);
}

void cblas_sgemm(
    const CBLAS_LAYOUT Layout, const CBLAS_TRANSPOSE TransA, const CBLAS_TRANSPOSE TransB,
    const int M, const int N, const int K, const float alpha,
    const float *A, const int lda, const float *B, const int ldb,
    const float beta, float *C, const int ldc
) {
    gemmImpl<float>(Layout, TransA, TransB, M, N, K, alpha, A, lda, B, ldb, beta, C, ldc);
}

void cblas_dgemm(
    const CBLAS_LAYOUT Layout, const CBLAS_TRANSPOSE TransA, const CBLAS_TRANSPOSE TransB,
    const int M, const int N, const int K, const double alpha,
    const double *A, const int lda, const double *B, const int ldb,
    const double beta, double *C, const int ldc
) {
    gemmImpl<double>(Layout, TransA, TransB, M, N, K, alpha, A, lda, B, ldb, beta, C, ldc);
}

void cblas_cgemm(
    const CBLAS_LAYOUT Layout, const CBLAS_TRANSPOSE TransA, const CBLAS_TRANSPOSE TransB,
    const int M, const int N, const int K, const void *alpha,
    const void *A, const int lda, const void *B, const int ldb,
    const void *beta, void *C, const int ldc
) {
    gemmImpl<cf_t>(
        Layout, TransA, TransB, M, N, K,
        *reinterpret_cast<const cf_t*>(alpha),
        reinterpret_cast<const cf_t*>(A), lda,
        reinterpret_cast<const cf_t*>(B), ldb,
        *reinterpret_cast<const cf_t*>(beta),
        reinterpret_cast<cf_t*>(C), ldc
    );
}

void cblas_zgemm(
    const CBLAS_LAYOUT Layout, const CBLAS_TRANSPOSE TransA, const CBLAS_TRANSPOSE TransB,
    const int M, const int N, const int K, const void *alpha,
    const void *A, const int lda, const void *B, const int ldb,
    const void *beta, void *C, const int ldc
) {
    gemmImpl<cd_t>(
        Layout, TransA, TransB, M, N, K,
        *reinterpret_cast<const cd_t*>(alpha),
        reinterpret_cast<const cd_t*>(A), lda,
        reinterpret_cast<const cd_t*>(B), ldb,
        *reinterpret_cast<const cd_t*>(beta),
        reinterpret_cast<cd_t*>(C), ldc
    );
}

lapack_int LAPACKE_sgesv_work(
    int matrix_layout, lapack_int n, lapack_int nrhs,
    float* a, lapack_int lda, lapack_int* ipiv, float* b, lapack_int ldb
) {
    return gesvImpl<float>(matrix_layout, n, nrhs, a, lda, ipiv, b, ldb);
}

lapack_int LAPACKE_dgesv_work(
    int matrix_layout, lapack_int n, lapack_int nrhs,
    double* a, lapack_int lda, lapack_int* ipiv, double* b, lapack_int ldb
) {
    return gesvImpl<double>(matrix_layout, n, nrhs, a, lda, ipiv, b, ldb);
}

lapack_int LAPACKE_cgesv_work(
    int matrix_layout, lapack_int n, lapack_int nrhs,
    lapack_complex_float* a, lapack_int lda, lapack_int* ipiv, lapack_complex_float* b, lapack_int ldb
) {
    return gesvImpl<cf_t>(
        matrix_layout, n, nrhs,
        reinterpret_cast<cf_t*>(a), lda, ipiv,
        reinterpret_cast<cf_t*>(b), ldb
    );
}

lapack_int LAPACKE_zgesv_work(
    int matrix_layout, lapack_int n, lapack_int nrhs,
    lapack_complex_double* a, lapack_int lda, lapack_int* ipiv, lapack_complex_double* b, lapack_int ldb
) {
    return gesvImpl<cd_t>(
        matrix_layout, n, nrhs,
        reinterpret_cast<cd_t*>(a), lda, ipiv,
        reinterpret_cast<cd_t*>(b), ldb
    );
}

lapack_int LAPACKE_sposv_work(
    int matrix_layout, char uplo, lapack_int n, lapack_int nrhs,
    float* a, lapack_int lda, float* b, lapack_int ldb
) {
    return posvImpl<float>(matrix_layout, uplo, n, nrhs, a, lda, b, ldb);
}

lapack_int LAPACKE_cposv_work(
    int matrix_layout, char uplo, lapack_int n, lapack_int nrhs,
    lapack_complex_float* a, lapack_int lda, lapack_complex_float* b, lapack_int ldb
) {
    return posvImpl<cf_t>(
        matrix_layout, uplo, n, nrhs,
        reinterpret_cast<cf_t*>(a), lda,
        reinterpret_cast<cf_t*>(b), ldb
    );
}

lapack_int LAPACKE_spotrf_work(int matrix_layout, char uplo, lapack_int n, float* a, lapack_int lda) {
    return potrfImpl<float>(matrix_layout, uplo, n, a, lda);
}

lapack_int LAPACKE_cpotrf_work(int matrix_layout, char uplo, lapack_int n, lapack_complex_float* a, lapack_int lda) {
    return potrfImpl<cf_t>(matrix_layout, uplo, n, reinterpret_cast<cf_t*>(a), lda);
}

lapack_int LAPACKE_sgetrf_work(int matrix_layout, lapack_int m, lapack_int n, float* a, lapack_int lda, lapack_int* ipiv) {
    return getrfImpl<float>(matrix_layout, m, n, a, lda, ipiv);
}

lapack_int LAPACKE_dgetrf_work(int matrix_layout, lapack_int m, lapack_int n, double* a, lapack_int lda, lapack_int* ipiv) {
    return getrfImpl<double>(matrix_layout, m, n, a, lda, ipiv);
}

lapack_int LAPACKE_cgetrf_work(int matrix_layout, lapack_int m, lapack_int n, lapack_complex_float* a, lapack_int lda, lapack_int* ipiv) {
    return getrfImpl<cf_t>(matrix_layout, m, n, reinterpret_cast<cf_t*>(a), lda, ipiv);
}

lapack_int LAPACKE_sgetri_work(int matrix_layout, lapack_int n, float* a, lapack_int lda, const lapack_int* ipiv, float* work, lapack_int lwork) {
    return getriImpl<float>(matrix_layout, n, a, lda, ipiv, work, lwork);
}

lapack_int LAPACKE_dgetri_work(int matrix_layout, lapack_int n, double* a, lapack_int lda, const lapack_int* ipiv, double* work, lapack_int lwork) {
    return getriImpl<double>(matrix_layout, n, a, lda, ipiv, work, lwork);
}

lapack_int LAPACKE_cgetri_work(int matrix_layout, lapack_int n, lapack_complex_float* a, lapack_int lda, const lapack_int* ipiv, lapack_complex_float* work, lapack_int lwork) {
    return getriImpl<cf_t>(matrix_layout, n, reinterpret_cast<cf_t*>(a), lda, ipiv, reinterpret_cast<cf_t*>(work), lwork);
}

lapack_int LAPACKE_dgeqrf_work(
    int matrix_layout, lapack_int m, lapack_int n,
    double* a, lapack_int lda, double* tau,
    double* work, lapack_int lwork
) {
    if (lwork == -1) {
        if (work) work[0] = static_cast<double>(std::max(1, n));
        return 0;
    }
    if (m <= 0 || n <= 0 || !a) return -1;
    ColMat<double> matA;
    loadMatrix(matrix_layout, m, n, a, lda, matA);
    Eigen::HouseholderQR<ColMat<double>> qr(matA);
    const ColMat<double> r = qr.matrixQR();
    storeMatrix(matrix_layout, m, n, r, a, lda);
    if (tau) {
        const auto& coeffs = qr.hCoeffs();
        for (int i = 0; i < std::min(m, n); ++i) tau[i] = coeffs(i);
    }
    return 0;
}

lapack_int LAPACKE_sgesvd_work(
    int matrix_layout, char jobu, char jobvt,
    lapack_int m, lapack_int n,
    float* a, lapack_int lda, float* s,
    float* u, lapack_int ldu, float* vt, lapack_int ldvt,
    float* work, lapack_int lwork
) {
    return gesvdImpl<float, float>(matrix_layout, jobu, jobvt, m, n, a, lda, s, u, ldu, vt, ldvt, work, lwork);
}

lapack_int LAPACKE_dgesvd_work(
    int matrix_layout, char jobu, char jobvt,
    lapack_int m, lapack_int n,
    double* a, lapack_int lda, double* s,
    double* u, lapack_int ldu, double* vt, lapack_int ldvt,
    double* work, lapack_int lwork
) {
    return gesvdImpl<double, double>(matrix_layout, jobu, jobvt, m, n, a, lda, s, u, ldu, vt, ldvt, work, lwork);
}

lapack_int LAPACKE_cgesvd_work(
    int matrix_layout, char jobu, char jobvt,
    lapack_int m, lapack_int n,
    lapack_complex_float* a, lapack_int lda, float* s,
    lapack_complex_float* u, lapack_int ldu,
    lapack_complex_float* vt, lapack_int ldvt,
    lapack_complex_float* work, lapack_int lwork, float* /*rwork*/
) {
    return gesvdImpl<cf_t, float>(
        matrix_layout, jobu, jobvt, m, n,
        reinterpret_cast<cf_t*>(a), lda, s,
        reinterpret_cast<cf_t*>(u), ldu,
        reinterpret_cast<cf_t*>(vt), ldvt,
        reinterpret_cast<cf_t*>(work), lwork
    );
}

lapack_int LAPACKE_zgesvd_work(
    int matrix_layout, char jobu, char jobvt,
    lapack_int m, lapack_int n,
    lapack_complex_double* a, lapack_int lda, double* s,
    lapack_complex_double* u, lapack_int ldu,
    lapack_complex_double* vt, lapack_int ldvt,
    lapack_complex_double* work, lapack_int lwork, double* /*rwork*/
) {
    return gesvdImpl<cd_t, double>(
        matrix_layout, jobu, jobvt, m, n,
        reinterpret_cast<cd_t*>(a), lda, s,
        reinterpret_cast<cd_t*>(u), ldu,
        reinterpret_cast<cd_t*>(vt), ldvt,
        reinterpret_cast<cd_t*>(work), lwork
    );
}

lapack_int LAPACKE_ssyev_work(
    int matrix_layout, char jobz, char uplo, lapack_int n,
    float* a, lapack_int lda, float* w, float* work, lapack_int lwork
) {
    if (lwork == -1) {
        if (work) work[0] = static_cast<float>(std::max(1, 3 * n));
        return 0;
    }
    if (n <= 0 || !a || !w) return -1;
    ColMat<float> matA;
    loadMatrix(matrix_layout, n, n, a, lda, matA);
    const bool isLower = (uplo == 'L' || uplo == 'l');
    for (int i = 0; i < n; ++i) {
        for (int j = i + 1; j < n; ++j) {
            if (isLower) matA(i, j) = matA(j, i);
            else matA(j, i) = matA(i, j);
        }
    }
    const bool wantVec = (jobz == 'V' || jobz == 'v');
    Eigen::SelfAdjointEigenSolver<ColMat<float>> es(matA, wantVec ? Eigen::ComputeEigenvectors : Eigen::EigenvaluesOnly);
    if (es.info() != Eigen::Success) return 1;
    const auto& evals = es.eigenvalues();
    for (int i = 0; i < n; ++i) w[i] = evals(i);
    if (wantVec) {
        storeMatrix(matrix_layout, n, n, es.eigenvectors(), a, lda);
    }
    return 0;
}

lapack_int LAPACKE_cheev_work(
    int matrix_layout, char jobz, char uplo, lapack_int n,
    lapack_complex_float* a, lapack_int lda, float* w,
    lapack_complex_float* work, lapack_int lwork, float* /*rwork*/
) {
    if (lwork == -1) {
        if (work) *reinterpret_cast<cf_t*>(work) = cf_t(static_cast<float>(std::max(1, 2 * n)), 0.0f);
        return 0;
    }
    if (n <= 0 || !a || !w) return -1;
    ColMat<cf_t> matA;
    loadMatrix(matrix_layout, n, n, reinterpret_cast<cf_t*>(a), lda, matA);
    const bool isLower = (uplo == 'L' || uplo == 'l');
    for (int i = 0; i < n; ++i) {
        matA(i, i) = cf_t(matA(i, i).real(), 0.0f);
        for (int j = i + 1; j < n; ++j) {
            if (isLower) matA(i, j) = std::conj(matA(j, i));
            else matA(j, i) = std::conj(matA(i, j));
        }
    }
    const bool wantVec = (jobz == 'V' || jobz == 'v');
    Eigen::SelfAdjointEigenSolver<ColMat<cf_t>> es(matA, wantVec ? Eigen::ComputeEigenvectors : Eigen::EigenvaluesOnly);
    if (es.info() != Eigen::Success) return 1;
    const auto& evals = es.eigenvalues();
    for (int i = 0; i < n; ++i) w[i] = evals(i);
    if (wantVec) {
        storeMatrix(matrix_layout, n, n, es.eigenvectors(), reinterpret_cast<cf_t*>(a), lda);
    }
    return 0;
}

lapack_int LAPACKE_cgeev_work(
    int matrix_layout, char jobvl, char jobvr, lapack_int n,
    lapack_complex_float* a, lapack_int lda, lapack_complex_float* w,
    lapack_complex_float* vl, lapack_int ldvl,
    lapack_complex_float* vr, lapack_int ldvr,
    lapack_complex_float* work, lapack_int lwork, float* /*rwork*/
) {
    if (lwork == -1) {
        if (work) *reinterpret_cast<cf_t*>(work) = cf_t(static_cast<float>(std::max(1, 2 * n)), 0.0f);
        return 0;
    }
    if (n <= 0 || !a || !w) return -1;
    ColMat<cf_t> matA;
    loadMatrix(matrix_layout, n, n, reinterpret_cast<cf_t*>(a), lda, matA);
    Eigen::ComplexEigenSolver<ColMat<cf_t>> ces(matA, true);
    if (ces.info() != Eigen::Success) return 1;
    auto* wPtr = reinterpret_cast<cf_t*>(w);
    const auto& evals = ces.eigenvalues();
    for (int i = 0; i < n; ++i) wPtr[i] = evals(i);
    if (vr && (jobvr == 'V' || jobvr == 'v')) {
        storeMatrix(matrix_layout, n, n, ces.eigenvectors(), reinterpret_cast<cf_t*>(vr), ldvr);
    }
    if (vl && (jobvl == 'V' || jobvl == 'v')) {
        // Left eigenvectors satisfy VL^H * A = D * VL^H -> inverse of right eigenvector matrix transposed/conjugated
        ColMat<cf_t> invV = ces.eigenvectors().inverse().adjoint();
        storeMatrix(matrix_layout, n, n, invV, reinterpret_cast<cf_t*>(vl), ldvl);
    }
    return 0;
}

lapack_int LAPACKE_zgeev_work(
    int matrix_layout, char jobvl, char jobvr, lapack_int n,
    lapack_complex_double* a, lapack_int lda, lapack_complex_double* w,
    lapack_complex_double* vl, lapack_int ldvl,
    lapack_complex_double* vr, lapack_int ldvr,
    lapack_complex_double* work, lapack_int lwork, double* /*rwork*/
) {
    if (lwork == -1) {
        if (work) *reinterpret_cast<cd_t*>(work) = cd_t(static_cast<double>(std::max(1, 2 * n)), 0.0);
        return 0;
    }
    if (n <= 0 || !a || !w) return -1;
    ColMat<cd_t> matA;
    loadMatrix(matrix_layout, n, n, reinterpret_cast<cd_t*>(a), lda, matA);
    Eigen::ComplexEigenSolver<ColMat<cd_t>> ces(matA, true);
    if (ces.info() != Eigen::Success) return 1;
    auto* wPtr = reinterpret_cast<cd_t*>(w);
    const auto& evals = ces.eigenvalues();
    for (int i = 0; i < n; ++i) wPtr[i] = evals(i);
    if (vr && (jobvr == 'V' || jobvr == 'v')) {
        storeMatrix(matrix_layout, n, n, ces.eigenvectors(), reinterpret_cast<cd_t*>(vr), ldvr);
    }
    if (vl && (jobvl == 'V' || jobvl == 'v')) {
        ColMat<cd_t> invV = ces.eigenvectors().inverse().adjoint();
        storeMatrix(matrix_layout, n, n, invV, reinterpret_cast<cd_t*>(vl), ldvl);
    }
    return 0;
}

lapack_int LAPACKE_cggev_work(
    int matrix_layout, char jobvl, char jobvr, lapack_int n,
    lapack_complex_float* a, lapack_int lda,
    lapack_complex_float* b, lapack_int ldb,
    lapack_complex_float* alpha, lapack_complex_float* beta,
    lapack_complex_float* vl, lapack_int ldvl,
    lapack_complex_float* vr, lapack_int ldvr,
    lapack_complex_float* work, lapack_int lwork, float* /*rwork*/
) {
    if (lwork == -1) {
        if (work) *reinterpret_cast<cf_t*>(work) = cf_t(static_cast<float>(std::max(1, 2 * n)), 0.0f);
        return 0;
    }
    if (n <= 0 || !a || !b || !alpha || !beta) return -1;
    ColMat<cf_t> matA, matB;
    loadMatrix(matrix_layout, n, n, reinterpret_cast<cf_t*>(a), lda, matA);
    loadMatrix(matrix_layout, n, n, reinterpret_cast<cf_t*>(b), ldb, matB);
    // Reduce to regular eigenproblem B^-1 * A (regularized if needed)
    Eigen::FullPivLU<ColMat<cf_t>> luB(matB);
    if (!luB.isInvertible()) {
        matB += cf_t(1e-6f, 0.0f) * ColMat<cf_t>::Identity(n, n);
    }
    ColMat<cf_t> matM = matB.fullPivLu().solve(matA);
    Eigen::ComplexEigenSolver<ColMat<cf_t>> ces(matM, true);
    if (ces.info() != Eigen::Success) return 1;

    auto* alphaPtr = reinterpret_cast<cf_t*>(alpha);
    auto* betaPtr = reinterpret_cast<cf_t*>(beta);
    const auto& evals = ces.eigenvalues();
    for (int i = 0; i < n; ++i) {
        alphaPtr[i] = evals(i);
        betaPtr[i] = cf_t(1.0f, 0.0f);
    }
    if (vr && (jobvr == 'V' || jobvr == 'v')) {
        storeMatrix(matrix_layout, n, n, ces.eigenvectors(), reinterpret_cast<cf_t*>(vr), ldvr);
    }
    if (vl && (jobvl == 'V' || jobvl == 'v')) {
        ColMat<cf_t> invV = ces.eigenvectors().inverse().adjoint();
        storeMatrix(matrix_layout, n, n, invV, reinterpret_cast<cf_t*>(vl), ldvl);
    }
    return 0;
}

lapack_int LAPACKE_zggev_work(
    int matrix_layout, char jobvl, char jobvr, lapack_int n,
    lapack_complex_double* a, lapack_int lda,
    lapack_complex_double* b, lapack_int ldb,
    lapack_complex_double* alpha, lapack_complex_double* beta,
    lapack_complex_double* vl, lapack_int ldvl,
    lapack_complex_double* vr, lapack_int ldvr,
    lapack_complex_double* work, lapack_int lwork, double* /*rwork*/
) {
    if (lwork == -1) {
        if (work) *reinterpret_cast<cd_t*>(work) = cd_t(static_cast<double>(std::max(1, 2 * n)), 0.0);
        return 0;
    }
    if (n <= 0 || !a || !b || !alpha || !beta) return -1;
    ColMat<cd_t> matA, matB;
    loadMatrix(matrix_layout, n, n, reinterpret_cast<cd_t*>(a), lda, matA);
    loadMatrix(matrix_layout, n, n, reinterpret_cast<cd_t*>(b), ldb, matB);
    Eigen::FullPivLU<ColMat<cd_t>> luB(matB);
    if (!luB.isInvertible()) {
        matB += cd_t(1e-9, 0.0) * ColMat<cd_t>::Identity(n, n);
    }
    ColMat<cd_t> matM = matB.fullPivLu().solve(matA);
    Eigen::ComplexEigenSolver<ColMat<cd_t>> ces(matM, true);
    if (ces.info() != Eigen::Success) return 1;

    auto* alphaPtr = reinterpret_cast<cd_t*>(alpha);
    auto* betaPtr = reinterpret_cast<cd_t*>(beta);
    const auto& evals = ces.eigenvalues();
    for (int i = 0; i < n; ++i) {
        alphaPtr[i] = evals(i);
        betaPtr[i] = cd_t(1.0, 0.0);
    }
    if (vr && (jobvr == 'V' || jobvr == 'v')) {
        storeMatrix(matrix_layout, n, n, ces.eigenvectors(), reinterpret_cast<cd_t*>(vr), ldvr);
    }
    if (vl && (jobvl == 'V' || jobvl == 'v')) {
        ColMat<cd_t> invV = ces.eigenvectors().inverse().adjoint();
        storeMatrix(matrix_layout, n, n, invV, reinterpret_cast<cd_t*>(vl), ldvl);
    }
    return 0;
}

} // extern "C"
