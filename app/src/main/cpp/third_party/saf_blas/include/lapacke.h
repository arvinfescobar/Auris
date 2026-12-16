#ifndef CINENCCI_SAF_LAPACKE_H
#define CINENCCI_SAF_LAPACKE_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef int lapack_int;
typedef int lapack_logical;

typedef struct _cinencci_lapack_complex_float {
    float real;
    float imag;
} lapack_complex_float;

typedef struct _cinencci_lapack_complex_double {
    double real;
    double imag;
} lapack_complex_double;

#define LAPACK_ROW_MAJOR 101
#define LAPACK_COL_MAJOR 102

lapack_int LAPACKE_sgesv_work(
    int matrix_layout, lapack_int n, lapack_int nrhs,
    float* a, lapack_int lda, lapack_int* ipiv,
    float* b, lapack_int ldb
);
lapack_int LAPACKE_dgesv_work(
    int matrix_layout, lapack_int n, lapack_int nrhs,
    double* a, lapack_int lda, lapack_int* ipiv,
    double* b, lapack_int ldb
);
lapack_int LAPACKE_cgesv_work(
    int matrix_layout, lapack_int n, lapack_int nrhs,
    lapack_complex_float* a, lapack_int lda, lapack_int* ipiv,
    lapack_complex_float* b, lapack_int ldb
);
lapack_int LAPACKE_zgesv_work(
    int matrix_layout, lapack_int n, lapack_int nrhs,
    lapack_complex_double* a, lapack_int lda, lapack_int* ipiv,
    lapack_complex_double* b, lapack_int ldb
);

lapack_int LAPACKE_sposv_work(
    int matrix_layout, char uplo, lapack_int n, lapack_int nrhs,
    float* a, lapack_int lda, float* b, lapack_int ldb
);
lapack_int LAPACKE_cposv_work(
    int matrix_layout, char uplo, lapack_int n, lapack_int nrhs,
    lapack_complex_float* a, lapack_int lda, lapack_complex_float* b, lapack_int ldb
);

lapack_int LAPACKE_spotrf_work(
    int matrix_layout, char uplo, lapack_int n, float* a, lapack_int lda
);
lapack_int LAPACKE_cpotrf_work(
    int matrix_layout, char uplo, lapack_int n, lapack_complex_float* a, lapack_int lda
);

lapack_int LAPACKE_sgetrf_work(
    int matrix_layout, lapack_int m, lapack_int n,
    float* a, lapack_int lda, lapack_int* ipiv
);
lapack_int LAPACKE_dgetrf_work(
    int matrix_layout, lapack_int m, lapack_int n,
    double* a, lapack_int lda, lapack_int* ipiv
);
lapack_int LAPACKE_cgetrf_work(
    int matrix_layout, lapack_int m, lapack_int n,
    lapack_complex_float* a, lapack_int lda, lapack_int* ipiv
);

lapack_int LAPACKE_sgetri_work(
    int matrix_layout, lapack_int n, float* a, lapack_int lda,
    const lapack_int* ipiv, float* work, lapack_int lwork
);
lapack_int LAPACKE_dgetri_work(
    int matrix_layout, lapack_int n, double* a, lapack_int lda,
    const lapack_int* ipiv, double* work, lapack_int lwork
);
lapack_int LAPACKE_cgetri_work(
    int matrix_layout, lapack_int n, lapack_complex_float* a, lapack_int lda,
    const lapack_int* ipiv, lapack_complex_float* work, lapack_int lwork
);

lapack_int LAPACKE_dgeqrf_work(
    int matrix_layout, lapack_int m, lapack_int n,
    double* a, lapack_int lda, double* tau,
    double* work, lapack_int lwork
);

lapack_int LAPACKE_sgesvd_work(
    int matrix_layout, char jobu, char jobvt,
    lapack_int m, lapack_int n,
    float* a, lapack_int lda, float* s,
    float* u, lapack_int ldu, float* vt, lapack_int ldvt,
    float* work, lapack_int lwork
);
lapack_int LAPACKE_dgesvd_work(
    int matrix_layout, char jobu, char jobvt,
    lapack_int m, lapack_int n,
    double* a, lapack_int lda, double* s,
    double* u, lapack_int ldu, double* vt, lapack_int ldvt,
    double* work, lapack_int lwork
);
lapack_int LAPACKE_cgesvd_work(
    int matrix_layout, char jobu, char jobvt,
    lapack_int m, lapack_int n,
    lapack_complex_float* a, lapack_int lda, float* s,
    lapack_complex_float* u, lapack_int ldu,
    lapack_complex_float* vt, lapack_int ldvt,
    lapack_complex_float* work, lapack_int lwork, float* rwork
);
lapack_int LAPACKE_zgesvd_work(
    int matrix_layout, char jobu, char jobvt,
    lapack_int m, lapack_int n,
    lapack_complex_double* a, lapack_int lda, double* s,
    lapack_complex_double* u, lapack_int ldu,
    lapack_complex_double* vt, lapack_int ldvt,
    lapack_complex_double* work, lapack_int lwork, double* rwork
);

lapack_int LAPACKE_ssyev_work(
    int matrix_layout, char jobz, char uplo, lapack_int n,
    float* a, lapack_int lda, float* w,
    float* work, lapack_int lwork
);
lapack_int LAPACKE_cheev_work(
    int matrix_layout, char jobz, char uplo, lapack_int n,
    lapack_complex_float* a, lapack_int lda, float* w,
    lapack_complex_float* work, lapack_int lwork, float* rwork
);

lapack_int LAPACKE_cgeev_work(
    int matrix_layout, char jobvl, char jobvr, lapack_int n,
    lapack_complex_float* a, lapack_int lda, lapack_complex_float* w,
    lapack_complex_float* vl, lapack_int ldvl,
    lapack_complex_float* vr, lapack_int ldvr,
    lapack_complex_float* work, lapack_int lwork, float* rwork
);
lapack_int LAPACKE_zgeev_work(
    int matrix_layout, char jobvl, char jobvr, lapack_int n,
    lapack_complex_double* a, lapack_int lda, lapack_complex_double* w,
    lapack_complex_double* vl, lapack_int ldvl,
    lapack_complex_double* vr, lapack_int ldvr,
    lapack_complex_double* work, lapack_int lwork, double* rwork
);

lapack_int LAPACKE_cggev_work(
    int matrix_layout, char jobvl, char jobvr, lapack_int n,
    lapack_complex_float* a, lapack_int lda,
    lapack_complex_float* b, lapack_int ldb,
    lapack_complex_float* alpha, lapack_complex_float* beta,
    lapack_complex_float* vl, lapack_int ldvl,
    lapack_complex_float* vr, lapack_int ldvr,
    lapack_complex_float* work, lapack_int lwork, float* rwork
);
lapack_int LAPACKE_zggev_work(
    int matrix_layout, char jobvl, char jobvr, lapack_int n,
    lapack_complex_double* a, lapack_int lda,
    lapack_complex_double* b, lapack_int ldb,
    lapack_complex_double* alpha, lapack_complex_double* beta,
    lapack_complex_double* vl, lapack_int ldvl,
    lapack_complex_double* vr, lapack_int ldvr,
    lapack_complex_double* work, lapack_int lwork, double* rwork
);

#ifdef __cplusplus
}
#endif

#endif // CINENCCI_SAF_LAPACKE_H
